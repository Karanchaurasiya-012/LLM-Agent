package com.chatgptclone.backend.service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

import org.springframework.stereotype.Service;

import com.chatgptclone.backend.dto.ProviderModelResponse;
import com.chatgptclone.backend.exception.BadRequestException;
import com.chatgptclone.backend.model.CustomModel;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
public class LlmProxyService {

	private final ObjectMapper objectMapper;
	private final SecretCryptoService secretCryptoService;
	private final SsrfGuardService ssrfGuardService;
	private final HttpClient httpClient;

	public LlmProxyService(
			ObjectMapper objectMapper,
			SecretCryptoService secretCryptoService,
			SsrfGuardService ssrfGuardService
	) {
		this.objectMapper = objectMapper;
		this.secretCryptoService = secretCryptoService;
		this.ssrfGuardService = ssrfGuardService;
		// Never follow redirects — a 302 to localhost/metadata would bypass save-time checks.
		this.httpClient = HttpClient.newBuilder()
				.connectTimeout(Duration.ofSeconds(15))
				.followRedirects(HttpClient.Redirect.NEVER)
				.build();
	}

	public List<ProviderModelResponse> listProviderModels(CustomModel customModel) {
		String url = joinUrl(customModel.getBaseUrl(), "/models");
		ssrfGuardService.assertOutboundUrlSafe(url);
		HttpRequest.Builder builder = HttpRequest.newBuilder()
				.uri(URI.create(url))
				.timeout(Duration.ofSeconds(30))
				.GET()
				.header("Accept", "application/json");

		applyAuth(builder, customModel);

		try {
			HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() >= 400) {
				throw new BadRequestException(providerErrorMessage(response.statusCode(), response.body()));
			}

			JsonNode root = objectMapper.readTree(response.body());
			JsonNode data = root.get("data");
			List<ProviderModelResponse> models = new ArrayList<>();
			if (data != null && data.isArray()) {
				for (JsonNode item : data) {
					String id = normalizeModelId(text(item, "id"));
					if (id == null || id.isBlank()) {
						continue;
					}
					models.add(ProviderModelResponse.builder()
							.id(id)
							.ownedBy(text(item, "owned_by"))
							.build());
				}
			}
			return models;
		} catch (BadRequestException ex) {
			throw ex;
		} catch (Exception ex) {
			throw new BadRequestException(
					"Could not reach model API at " + customModel.getBaseUrl() + ". Is the server running?"
			);
		}
	}

	public void streamChatCompletion(
			CustomModel customModel,
			String modelName,
			List<Map<String, Object>> messages,
			Consumer<String> onToken,
			Runnable onComplete
	) {
		String url = joinUrl(customModel.getBaseUrl(), "/chat/completions");
		ssrfGuardService.assertOutboundUrlSafe(url);

		Map<String, Object> body = new LinkedHashMap<>();
		body.put("model", normalizeModelId(modelName));
		body.put("messages", messages);
		body.put("stream", true);

		byte[] payload;
		try {
			payload = objectMapper.writeValueAsBytes(body);
		} catch (Exception ex) {
			throw new BadRequestException("Failed to build chat request");
		}

		HttpRequest.Builder builder = HttpRequest.newBuilder()
				.uri(URI.create(url))
				.timeout(Duration.ofMinutes(5))
				.header("Content-Type", "application/json")
				.header("Accept", "text/event-stream")
				.POST(HttpRequest.BodyPublishers.ofByteArray(payload));

		applyAuth(builder, customModel);

		try {
			HttpResponse<InputStream> response = httpClient.send(
					builder.build(),
					HttpResponse.BodyHandlers.ofInputStream()
			);

			if (response.statusCode() >= 400) {
				String errorBody = new String(response.body().readAllBytes(), StandardCharsets.UTF_8);
				throw new BadRequestException(providerErrorMessage(response.statusCode(), errorBody));
			}

			try (BufferedReader reader = new BufferedReader(
					new InputStreamReader(response.body(), StandardCharsets.UTF_8)
			)) {
				String line;
				while ((line = reader.readLine()) != null) {
					if (line.isBlank()) {
						continue;
					}
					if (!line.startsWith("data:")) {
						continue;
					}
					String data = line.substring(5).trim();
					if (data.isEmpty()) {
						continue;
					}
					if ("[DONE]".equals(data)) {
						break;
					}

					JsonNode root = objectMapper.readTree(data);
					JsonNode errorNode = root.get("error");
					if (errorNode != null && !errorNode.isNull()) {
						String message = errorNode.isObject()
								? text(errorNode, "message")
								: errorNode.asString();
						throw new BadRequestException(
								message == null || message.isBlank()
										? "Model API returned an error"
										: message
						);
					}

					JsonNode choices = root.get("choices");
					if (choices == null || !choices.isArray() || choices.isEmpty()) {
						continue;
					}
					JsonNode delta = choices.get(0).get("delta");
					if (delta == null) {
						delta = choices.get(0).get("message");
					}
					if (delta == null) {
						continue;
					}
					String content = text(delta, "content");
					if (content != null && !content.isEmpty()) {
						onToken.accept(content);
					}
				}
			}

			onComplete.run();
		} catch (BadRequestException ex) {
			throw ex;
		} catch (IOException | InterruptedException ex) {
			if (ex instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
			throw new BadRequestException(
					"Chat request failed: " + (ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage())
			);
		} catch (Exception ex) {
			Throwable cause = ex.getCause() == null ? ex : ex.getCause();
			String detail = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
			throw new BadRequestException("Chat request failed: " + detail);
		}
	}

	public void writeSse(OutputStream outputStream, String event, Object data) throws IOException {
		String json = objectMapper.writeValueAsString(data);
		String payload = "event: " + event + "\n" + "data: " + json + "\n\n";
		outputStream.write(payload.getBytes(StandardCharsets.UTF_8));
		outputStream.flush();
	}

	public record GeneratedImage(byte[] bytes, String contentType, String fileName) {
	}

	/**
	 * OpenAI-compatible embeddings. Returns empty list when provider cannot embed.
	 */
	public List<Double> createEmbedding(CustomModel customModel, String modelName, String input) {
		if (customModel == null || input == null || input.isBlank()) {
			return List.of();
		}
		String url = joinUrl(customModel.getBaseUrl(), "/embeddings");
		ssrfGuardService.assertOutboundUrlSafe(url);

		Map<String, Object> body = new LinkedHashMap<>();
		body.put("model", normalizeModelId(modelName));
		body.put("input", input.length() > 8000 ? input.substring(0, 8000) : input);

		byte[] payload;
		try {
			payload = objectMapper.writeValueAsBytes(body);
		} catch (Exception ex) {
			return List.of();
		}

		HttpRequest.Builder builder = HttpRequest.newBuilder()
				.uri(URI.create(url))
				.timeout(Duration.ofSeconds(60))
				.header("Content-Type", "application/json")
				.header("Accept", "application/json")
				.POST(HttpRequest.BodyPublishers.ofByteArray(payload));
		applyAuth(builder, customModel);

		try {
			HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() >= 400) {
				return List.of();
			}
			JsonNode root = objectMapper.readTree(response.body());
			JsonNode data = root.get("data");
			if (data == null || !data.isArray() || data.isEmpty()) {
				return List.of();
			}
			JsonNode embedding = data.get(0).get("embedding");
			if (embedding == null || !embedding.isArray()) {
				return List.of();
			}
			List<Double> values = new ArrayList<>(embedding.size());
			for (JsonNode n : embedding) {
				values.add(n.asDouble());
			}
			return values;
		} catch (Exception ex) {
			return List.of();
		}
	}

	/**
	 * Generate images via OpenAI-compatible /images/generations, or Gemini native
	 * generateContent when the custom model points at Google Generative Language API.
	 */
	public List<GeneratedImage> generateImages(
			CustomModel customModel,
			String modelName,
			String prompt,
			String size
	) {
		String base = customModel.getBaseUrl() == null ? "" : customModel.getBaseUrl().toLowerCase(Locale.ROOT);
		if (isGeminiNativeBase(base)) {
			return generateImagesGemini(customModel, modelName, prompt);
		}
		try {
			return generateImagesOpenAiCompatible(customModel, modelName, prompt, size);
		} catch (BadRequestException ex) {
			// Gemini OpenAI-compat base often lacks /images/generations — fall back to native.
			if (base.contains("generativelanguage.googleapis.com") || base.contains("googleapis.com")) {
				return generateImagesGemini(customModel, modelName, prompt);
			}
			throw ex;
		}
	}

	private static boolean isGeminiNativeBase(String base) {
		return base.contains("generativelanguage.googleapis.com") && !base.contains("/openai");
	}

	private List<GeneratedImage> generateImagesOpenAiCompatible(
			CustomModel customModel,
			String modelName,
			String prompt,
			String size
	) {
		String url = joinUrl(customModel.getBaseUrl(), "/images/generations");
		ssrfGuardService.assertOutboundUrlSafe(url);

		Map<String, Object> body = new LinkedHashMap<>();
		body.put("model", normalizeModelId(modelName));
		body.put("prompt", prompt);
		body.put("n", 1);
		if (size != null && !size.isBlank()) {
			body.put("size", size.trim());
		}
		// Prefer embedded bytes so we do not depend on short-lived provider URLs.
		body.put("response_format", "b64_json");

		byte[] payload;
		try {
			payload = objectMapper.writeValueAsBytes(body);
		} catch (Exception ex) {
			throw new BadRequestException("Failed to build image request");
		}

		HttpRequest.Builder builder = HttpRequest.newBuilder()
				.uri(URI.create(url))
				.timeout(Duration.ofMinutes(3))
				.header("Content-Type", "application/json")
				.header("Accept", "application/json")
				.POST(HttpRequest.BodyPublishers.ofByteArray(payload));
		applyAuth(builder, customModel);

		try {
			HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() >= 400) {
				throw new BadRequestException(friendlyImageError(
						response.statusCode(),
						providerErrorMessage(response.statusCode(), response.body())
				));
			}
			return parseOpenAiImageResponse(response.body());
		} catch (BadRequestException ex) {
			throw ex;
		} catch (IOException | InterruptedException ex) {
			if (ex instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
			throw new BadRequestException(
					"Image request failed: " + (ex.getMessage() == null ? "connection error" : ex.getMessage())
			);
		} catch (Exception ex) {
			throw new BadRequestException("Image request failed: " + ex.getMessage());
		}
	}

	private List<GeneratedImage> parseOpenAiImageResponse(String body) {
		try {
			JsonNode root = objectMapper.readTree(body);
			JsonNode data = root.get("data");
			if (data == null || !data.isArray() || data.isEmpty()) {
				throw new BadRequestException("Image API returned no images");
			}

			List<GeneratedImage> images = new ArrayList<>();
			int index = 0;
			for (JsonNode item : data) {
				index++;
				String b64 = text(item, "b64_json");
				if (b64 != null && !b64.isBlank()) {
					byte[] bytes = Base64.getDecoder().decode(stripDataUrl(b64));
					images.add(new GeneratedImage(bytes, "image/png", "generated-" + index + ".png"));
					continue;
				}
				String imageUrl = text(item, "url");
				if (imageUrl != null && !imageUrl.isBlank()) {
					images.add(downloadImage(imageUrl, "generated-" + index + ".png"));
					continue;
				}
			}
			if (images.isEmpty()) {
				throw new BadRequestException("Image API returned no usable image data");
			}
			return images;
		} catch (BadRequestException ex) {
			throw ex;
		} catch (IllegalArgumentException ex) {
			throw new BadRequestException("Image API returned invalid base64 data");
		} catch (Exception ex) {
			throw new BadRequestException("Could not parse image API response");
		}
	}

	private List<GeneratedImage> generateImagesGemini(
			CustomModel customModel,
			String modelName,
			String prompt
	) {
		String modelId = normalizeModelId(modelName);
		if (modelId == null || modelId.isBlank()) {
			throw new BadRequestException("Image model is required");
		}

		String root = geminiApiRoot(customModel.getBaseUrl());
		String url = root + "/models/" + modelId + ":generateContent";
		ssrfGuardService.assertOutboundUrlSafe(url);

		Map<String, Object> part = Map.of("text", prompt);
		Map<String, Object> content = Map.of("parts", List.of(part));
		Map<String, Object> generationConfig = new LinkedHashMap<>();
		generationConfig.put("responseModalities", List.of("TEXT", "IMAGE"));

		Map<String, Object> body = new LinkedHashMap<>();
		body.put("contents", List.of(content));
		body.put("generationConfig", generationConfig);

		byte[] payload;
		try {
			payload = objectMapper.writeValueAsBytes(body);
		} catch (Exception ex) {
			throw new BadRequestException("Failed to build Gemini image request");
		}

		HttpRequest.Builder builder = HttpRequest.newBuilder()
				.uri(URI.create(url))
				.timeout(Duration.ofMinutes(3))
				.header("Content-Type", "application/json")
				.header("Accept", "application/json")
				.POST(HttpRequest.BodyPublishers.ofByteArray(payload));
		applyAuth(builder, customModel);
		// Gemini REST often wants key as query param when only x-goog-api-key is set; Bearer also works on many setups.
		appendGeminiKeyQueryIfNeeded(builder, customModel, url);

		try {
			HttpRequest request = builder.build();
			HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() >= 400) {
				throw new BadRequestException(friendlyImageError(
						response.statusCode(),
						providerErrorMessage(response.statusCode(), response.body())
				));
			}
			return parseGeminiImageResponse(response.body());
		} catch (BadRequestException ex) {
			throw ex;
		} catch (IOException | InterruptedException ex) {
			if (ex instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
			throw new BadRequestException(
					"Gemini image request failed: " + (ex.getMessage() == null ? "connection error" : ex.getMessage())
			);
		} catch (Exception ex) {
			throw new BadRequestException("Gemini image request failed: " + ex.getMessage());
		}
	}

	private void appendGeminiKeyQueryIfNeeded(HttpRequest.Builder builder, CustomModel customModel, String url) {
		// If URL already has key=, leave it. Otherwise rebuild URI with ?key= for Generative Language API.
		if (url.contains("key=")) {
			return;
		}
		if (customModel.getApiKey() == null || customModel.getApiKey().isBlank()) {
			return;
		}
		String key = secretCryptoService.decrypt(customModel.getApiKey());
		if (key == null || key.isBlank()) {
			return;
		}
		String sep = url.contains("?") ? "&" : "?";
		String withKey = url + sep + "key=" + key.trim();
		ssrfGuardService.assertOutboundUrlSafe(withKey);
		builder.uri(URI.create(withKey));
	}

	private static String geminiApiRoot(String baseUrl) {
		String base = baseUrl == null ? "" : baseUrl.trim();
		if (base.endsWith("/")) {
			base = base.substring(0, base.length() - 1);
		}
		// https://generativelanguage.googleapis.com/v1beta/openai → strip /openai
		int openaiIdx = base.toLowerCase(Locale.ROOT).indexOf("/openai");
		if (openaiIdx > 0) {
			base = base.substring(0, openaiIdx);
		}
		if (base.toLowerCase(Locale.ROOT).contains("/v1beta")
				|| base.toLowerCase(Locale.ROOT).contains("/v1")) {
			return base;
		}
		return base + "/v1beta";
	}

	private List<GeneratedImage> parseGeminiImageResponse(String body) {
		try {
			JsonNode root = objectMapper.readTree(body);
			JsonNode candidates = root.get("candidates");
			if (candidates == null || !candidates.isArray() || candidates.isEmpty()) {
				throw new BadRequestException(
						"Gemini returned no image. Use an image-capable model (e.g. gemini-2.0-flash-preview-image-generation)."
				);
			}

			List<GeneratedImage> images = new ArrayList<>();
			int index = 0;
			for (JsonNode candidate : candidates) {
				JsonNode parts = candidate.path("content").path("parts");
				if (!parts.isArray()) {
					continue;
				}
				for (JsonNode part : parts) {
					JsonNode inline = part.get("inlineData");
					if (inline == null) {
						inline = part.get("inline_data");
					}
					if (inline == null) {
						continue;
					}
					String mime = text(inline, "mimeType");
					if (mime == null) {
						mime = text(inline, "mime_type");
					}
					String data = text(inline, "data");
					if (data == null || data.isBlank()) {
						continue;
					}
					index++;
					byte[] bytes = Base64.getDecoder().decode(stripDataUrl(data));
					String contentType = (mime == null || mime.isBlank()) ? "image/png" : mime;
					String ext = contentType.contains("jpeg") || contentType.contains("jpg")
							? "jpg"
							: contentType.contains("webp") ? "webp" : "png";
					images.add(new GeneratedImage(bytes, contentType, "generated-" + index + "." + ext));
				}
			}
			if (images.isEmpty()) {
				throw new BadRequestException(
						"Gemini returned text only. Pick an image-generation capable Gemini model."
				);
			}
			return images;
		} catch (BadRequestException ex) {
			throw ex;
		} catch (IllegalArgumentException ex) {
			throw new BadRequestException("Gemini returned invalid image data");
		} catch (Exception ex) {
			throw new BadRequestException("Could not parse Gemini image response");
		}
	}

	private GeneratedImage downloadImage(String imageUrl, String fileName) {
		ssrfGuardService.assertOutboundUrlSafe(imageUrl);
		HttpRequest request = HttpRequest.newBuilder()
				.uri(URI.create(imageUrl))
				.timeout(Duration.ofSeconds(60))
				.GET()
				.header("Accept", "image/*,*/*")
				.build();
		try {
			HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
			if (response.statusCode() >= 400) {
				throw new BadRequestException("Could not download generated image (HTTP " + response.statusCode() + ")");
			}
			byte[] bytes = response.body();
			if (bytes == null || bytes.length == 0) {
				throw new BadRequestException("Downloaded image was empty");
			}
			if (bytes.length > 25L * 1024 * 1024) {
				throw new BadRequestException("Downloaded image exceeds size limit");
			}
			String contentType = response.headers().firstValue("Content-Type").orElse("image/png");
			if (contentType.contains(";")) {
				contentType = contentType.substring(0, contentType.indexOf(';')).trim();
			}
			return new GeneratedImage(bytes, contentType, fileName);
		} catch (BadRequestException ex) {
			throw ex;
		} catch (Exception ex) {
			throw new BadRequestException("Could not download generated image");
		}
	}

	private static String stripDataUrl(String value) {
		String raw = value.trim();
		int comma = raw.indexOf(',');
		if (raw.startsWith("data:") && comma > 0) {
			return raw.substring(comma + 1);
		}
		return raw;
	}

	private static String friendlyImageError(int status, String message) {
		String msg = message == null ? "" : message;
		String lower = msg.toLowerCase(Locale.ROOT);
		if (status == 404
				|| lower.contains("no such route")
				|| lower.contains("unknown endpoint")
				|| lower.contains("not found")) {
			return "This provider/model does not support image generation. "
					+ "Use OpenAI DALL·E / gpt-image, Gemini image model, or another images API.";
		}
		if (lower.contains("billing") || lower.contains("quota") || lower.contains("insufficient")) {
			return msg;
		}
		return msg.isBlank() ? "Image generation failed (HTTP " + status + ")" : msg;
	}

	private void applyAuth(HttpRequest.Builder builder, CustomModel customModel) {
		String base = customModel.getBaseUrl() == null ? "" : customModel.getBaseUrl().toLowerCase();

		// OpenRouter asks for these app-attribution headers (works with or without a key).
		if (base.contains("openrouter.ai")) {
			builder.header("HTTP-Referer", "http://localhost:3000");
			builder.header("X-Title", "LLM Agent");
		}

		if (customModel.getApiKey() == null || customModel.getApiKey().isBlank()) {
			return;
		}
		String key = secretCryptoService.decrypt(customModel.getApiKey());
		if (key == null || key.isBlank()) {
			return;
		}
		key = key.trim();
		builder.header("Authorization", "Bearer " + key);
		// Some Google keys also accept this header on non-OpenAI routes.
		if (base.contains("googleapis.com")) {
			builder.header("x-goog-api-key", key);
		}
	}

	private String joinUrl(String baseUrl, String path) {
		String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
		return base + path;
	}

	/** Google OpenAI-compat lists ids like "models/gemini-2.0-flash". */
	private String normalizeModelId(String modelId) {
		if (modelId == null) {
			return null;
		}
		String id = modelId.trim();
		if (id.startsWith("models/")) {
			return id.substring("models/".length());
		}
		return id;
	}

	private String text(JsonNode node, String field) {
		JsonNode value = node.get(field);
		return value == null || value.isNull() ? null : value.asString();
	}

	private String providerErrorMessage(int status, String body) {
		try {
			JsonNode root = objectMapper.readTree(body);
			if (root.isArray() && !root.isEmpty()) {
				root = root.get(0);
			}
			JsonNode error = root.get("error");
			if (error != null) {
				if (error.isObject()) {
					String message = text(error, "message");
					if (message != null && !message.isBlank()) {
						return message;
					}
				} else if (error.isString()) {
					return error.asString();
				}
			}
			String message = text(root, "message");
			if (message != null && !message.isBlank()) {
				return message;
			}
		} catch (Exception ignored) {
			// fall through
		}
		return "Model API returned HTTP " + status;
	}
}
