package com.chatgptclone.backend.service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.chatgptclone.backend.dto.FileResponse;
import com.chatgptclone.backend.exception.BadRequestException;
import com.chatgptclone.backend.exception.NotFoundException;
import com.chatgptclone.backend.model.MessageAttachment;
import com.chatgptclone.backend.model.UploadedFile;
import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.repository.UploadedFileRepository;

import jakarta.annotation.PostConstruct;

@Service
public class FileStorageService {

	private static final long DEFAULT_MAX_FILE_BYTES = 25L * 1024 * 1024;
	private static final int MAX_FILES_PER_UPLOAD = 10;
	private static final int MAX_TEXT_CHARS = 40_000;
	private static final long MAX_INLINE_MEDIA_BYTES = 12L * 1024 * 1024;

	private static final Set<String> BLOCKED_EXTENSIONS = Set.of(
			"exe", "bat", "cmd", "com", "msi", "scr", "js", "jar", "sh", "ps1"
	);

	private final UploadedFileRepository uploadedFileRepository;
	private final Path rootDir;
	private final long maxFileBytes;

	public FileStorageService(
			UploadedFileRepository uploadedFileRepository,
			@Value("${app.upload.dir:uploads}") String uploadDir,
			@Value("${app.upload.max-file-bytes:26214400}") long maxFileBytes
	) {
		this.uploadedFileRepository = uploadedFileRepository;
		this.rootDir = Paths.get(uploadDir).toAbsolutePath().normalize();
		this.maxFileBytes = maxFileBytes > 0 ? maxFileBytes : DEFAULT_MAX_FILE_BYTES;
	}

	@PostConstruct
	void init() throws IOException {
		Files.createDirectories(rootDir);
	}

	public List<FileResponse> storeAll(User user, MultipartFile[] files) {
		return storeAll(user, files, null);
	}

	public List<FileResponse> storeAll(User user, MultipartFile[] files, String projectId) {
		if (files == null || files.length == 0) {
			throw new BadRequestException("No files provided");
		}
		if (files.length > MAX_FILES_PER_UPLOAD) {
			throw new BadRequestException("You can upload at most " + MAX_FILES_PER_UPLOAD + " files at once");
		}

		List<FileResponse> saved = new ArrayList<>();
		for (MultipartFile file : files) {
			if (file == null || file.isEmpty()) {
				continue;
			}
			saved.add(storeOne(user, file, projectId));
		}
		if (saved.isEmpty()) {
			throw new BadRequestException("No valid files provided");
		}
		return saved;
	}

	public FileResponse storeOne(User user, MultipartFile file) {
		return storeOne(user, file, null);
	}

	public FileResponse storeOne(User user, MultipartFile file, String projectId) {
		String originalName = sanitizeFilename(file.getOriginalFilename());
		String extension = extensionOf(originalName);
		if (BLOCKED_EXTENSIONS.contains(extension)) {
			throw new BadRequestException("File type not allowed: " + originalName);
		}

		long size = file.getSize();
		if (size <= 0) {
			throw new BadRequestException("File is empty: " + originalName);
		}
		if (size > maxFileBytes) {
			throw new BadRequestException(
					"File too large (" + originalName + "). Max size is " + (maxFileBytes / (1024 * 1024)) + " MB"
			);
		}

		String contentType = file.getContentType();
		if (contentType == null || contentType.isBlank() || MediaType.APPLICATION_OCTET_STREAM_VALUE.equals(contentType)) {
			contentType = guessContentType(originalName);
		}
		String kind = detectKind(contentType, extension);

		try {
			Path userDir = rootDir.resolve(user.getId()).normalize();
			Files.createDirectories(userDir);
			String storedName = UUID.randomUUID() + (extension.isBlank() ? "" : "." + extension);
			Path destination = userDir.resolve(storedName).normalize();
			if (!destination.startsWith(userDir)) {
				throw new BadRequestException("Invalid file path");
			}
			file.transferTo(destination);

			UploadedFile uploaded = uploadedFileRepository.save(UploadedFile.builder()
					.userId(user.getId())
					.projectId(projectId == null || projectId.isBlank() ? null : projectId.trim())
					.originalName(originalName)
					.storedName(storedName)
					.contentType(contentType)
					.sizeBytes(size)
					.kind(kind)
					.absolutePath(destination.toString())
					.build());

			return toResponse(uploaded);
		} catch (BadRequestException ex) {
			throw ex;
		} catch (Exception ex) {
			throw new BadRequestException("Could not store file: " + originalName);
		}
	}

	/**
	 * Persist provider-generated image bytes (base64 decode / downloaded URL).
	 */
	public UploadedFile storeBytes(
			User user,
			byte[] bytes,
			String originalName,
			String contentType,
			String projectId
	) {
		if (bytes == null || bytes.length == 0) {
			throw new BadRequestException("Generated image was empty");
		}
		if (bytes.length > maxFileBytes) {
			throw new BadRequestException(
					"Generated image too large. Max size is " + (maxFileBytes / (1024 * 1024)) + " MB"
			);
		}

		String safeName = sanitizeFilename(originalName);
		String extension = extensionOf(safeName);
		String resolvedType = contentType;
		if (resolvedType == null || resolvedType.isBlank() || MediaType.APPLICATION_OCTET_STREAM_VALUE.equals(resolvedType)) {
			resolvedType = guessContentType(safeName);
		}
		if (extension.isBlank()) {
			extension = extensionFromMime(resolvedType);
			if (!extension.isBlank() && !safeName.toLowerCase(Locale.ROOT).endsWith("." + extension)) {
				safeName = safeName + "." + extension;
			}
		}
		String kind = detectKind(resolvedType, extension);

		try {
			Path userDir = rootDir.resolve(user.getId()).normalize();
			Files.createDirectories(userDir);
			String storedName = UUID.randomUUID() + (extension.isBlank() ? "" : "." + extension);
			Path destination = userDir.resolve(storedName).normalize();
			if (!destination.startsWith(userDir)) {
				throw new BadRequestException("Invalid file path");
			}
			Files.write(destination, bytes);

			return uploadedFileRepository.save(UploadedFile.builder()
					.userId(user.getId())
					.projectId(projectId == null || projectId.isBlank() ? null : projectId.trim())
					.originalName(safeName)
					.storedName(storedName)
					.contentType(resolvedType)
					.sizeBytes(bytes.length)
					.kind(kind)
					.absolutePath(destination.toString())
					.build());
		} catch (BadRequestException ex) {
			throw ex;
		} catch (Exception ex) {
			throw new BadRequestException("Could not store generated image");
		}
	}

	private static String extensionFromMime(String contentType) {
		if (contentType == null) {
			return "png";
		}
		String type = contentType.toLowerCase(Locale.ROOT);
		if (type.contains("jpeg") || type.contains("jpg")) {
			return "jpg";
		}
		if (type.contains("webp")) {
			return "webp";
		}
		if (type.contains("gif")) {
			return "gif";
		}
		if (type.contains("png")) {
			return "png";
		}
		return "png";
	}

	public UploadedFile requireOwned(User user, String id) {
		return uploadedFileRepository.findByIdAndUserId(id, user.getId())
				.orElseThrow(() -> new NotFoundException("File not found"));
	}

	public List<UploadedFile> requireOwnedAll(User user, List<String> ids) {
		if (ids == null || ids.isEmpty()) {
			return List.of();
		}
		if (ids.size() > MAX_FILES_PER_UPLOAD) {
			throw new BadRequestException("Too many attachments");
		}
		List<UploadedFile> files = uploadedFileRepository.findByUserIdAndIdIn(user.getId(), ids);
		if (files.size() != ids.stream().distinct().count()) {
			throw new BadRequestException("One or more attachments were not found");
		}
		return files;
	}

	public Resource loadAsResource(User user, String id) {
		UploadedFile file = requireOwned(user, id);
		Path path = Paths.get(file.getAbsolutePath());
		if (!Files.exists(path)) {
			throw new NotFoundException("File missing on disk");
		}
		return new FileSystemResource(path);
	}

	public List<MessageAttachment> toMessageAttachments(List<UploadedFile> files) {
		return files.stream()
				.map(file -> MessageAttachment.builder()
						.id(file.getId())
						.originalName(file.getOriginalName())
						.contentType(file.getContentType())
						.sizeBytes(file.getSizeBytes())
						.kind(file.getKind())
						.build())
				.toList();
	}

	/**
	 * Builds OpenAI-compatible multimodal content for the current user turn.
	 */
	public Object buildUserContent(String text, List<UploadedFile> files) {
		String prompt = text == null ? "" : text.trim();
		if (files == null || files.isEmpty()) {
			return prompt;
		}

		List<Map<String, Object>> parts = new ArrayList<>();
		StringBuilder textBlock = new StringBuilder();
		if (!prompt.isBlank()) {
			textBlock.append(prompt);
		}

		for (UploadedFile file : files) {
			try {
				byte[] bytes = Files.readAllBytes(Paths.get(file.getAbsolutePath()));
				String kind = file.getKind();
				if ("image".equals(kind) && bytes.length <= MAX_INLINE_MEDIA_BYTES) {
					ensureTextPart(parts, textBlock);
					Map<String, Object> imageUrl = new LinkedHashMap<>();
					imageUrl.put("url", "data:" + safeMime(file.getContentType(), "image/png") + ";base64,"
							+ Base64.getEncoder().encodeToString(bytes));
					Map<String, Object> imagePart = new LinkedHashMap<>();
					imagePart.put("type", "image_url");
					imagePart.put("image_url", imageUrl);
					parts.add(imagePart);
					continue;
				}

				if ("audio".equals(kind) && bytes.length <= MAX_INLINE_MEDIA_BYTES) {
					ensureTextPart(parts, textBlock);
					Map<String, Object> inputAudio = new LinkedHashMap<>();
					inputAudio.put("data", Base64.getEncoder().encodeToString(bytes));
					inputAudio.put("format", audioFormat(file));
					Map<String, Object> audioPart = new LinkedHashMap<>();
					audioPart.put("type", "input_audio");
					audioPart.put("input_audio", inputAudio);
					parts.add(audioPart);
					continue;
				}

				String extracted = extractText(file, bytes);
				if (extracted != null && !extracted.isBlank()) {
					if (!textBlock.isEmpty()) {
						textBlock.append("\n\n");
					}
					textBlock.append("----- Attached file: ")
							.append(file.getOriginalName())
							.append(" -----\n")
							.append(extracted);
				} else {
					if (!textBlock.isEmpty()) {
						textBlock.append("\n\n");
					}
					textBlock.append("[Attached ")
							.append(kind)
							.append(" file: ")
							.append(file.getOriginalName())
							.append(" (")
							.append(file.getContentType())
							.append(", ")
							.append(file.getSizeBytes())
							.append(" bytes). The model should use any available multimodal understanding for this file.]");
				}
			} catch (Exception ex) {
				if (!textBlock.isEmpty()) {
					textBlock.append("\n\n");
				}
				textBlock.append("[Could not read attached file: ")
						.append(file.getOriginalName())
						.append("]");
			}
		}

		if (!textBlock.isEmpty()) {
			ensureTextPart(parts, textBlock);
		}

		boolean hasText = parts.stream().anyMatch(part -> "text".equals(part.get("type")));
		if (!hasText && !parts.isEmpty()) {
			Map<String, Object> textPart = new LinkedHashMap<>();
			textPart.put("type", "text");
			textPart.put("text", prompt.isBlank() ? "Please analyze the attached file(s)." : prompt);
			parts.add(0, textPart);
		}

		if (parts.isEmpty()) {
			return prompt.isBlank() ? "Please review the attached files." : prompt;
		}
		if (parts.size() == 1 && "text".equals(parts.get(0).get("type"))) {
			return String.valueOf(parts.get(0).get("text"));
		}
		return parts;
	}

	public List<UploadedFile> listProjectFiles(User user, String projectId) {
		return uploadedFileRepository.findByUserIdAndProjectIdOrderByCreatedAtDesc(user.getId(), projectId);
	}

	public List<FileResponse> listProjectFileResponses(User user, String projectId) {
		return listProjectFiles(user, projectId).stream().map(this::toResponse).toList();
	}

	public void deleteOwnedFile(User user, String fileId) {
		UploadedFile file = requireOwned(user, fileId);
		deletePhysical(file);
		uploadedFileRepository.delete(file);
	}

	public void deleteProjectFiles(User user, String projectId) {
		List<UploadedFile> files = listProjectFiles(user, projectId);
		for (UploadedFile file : files) {
			deletePhysical(file);
		}
		uploadedFileRepository.deleteAll(files);
	}

	/**
	 * Extract readable text from a stored file (PDF / text-like). Null if binary.
	 */
	public String extractFileText(UploadedFile file) {
		if (file == null || file.getAbsolutePath() == null) {
			return null;
		}
		try {
			byte[] bytes = Files.readAllBytes(Paths.get(file.getAbsolutePath()));
			return extractText(file, bytes);
		} catch (Exception ex) {
			return null;
		}
	}

	/**
	 * Builds a compact text brief of project files for the LLM system context.
	 */
	public String buildProjectContext(List<UploadedFile> files) {
		if (files == null || files.isEmpty()) {
			return "";
		}
		StringBuilder out = new StringBuilder();
		out.append("The user is working inside a project. Use these project files as primary context.\n");
		int budget = MAX_TEXT_CHARS * 2;
		for (UploadedFile file : files) {
			if (budget <= 0) {
				out.append("\n…(additional project files omitted due to size)\n");
				break;
			}
			out.append("\n--- File: ").append(file.getOriginalName()).append(" ---\n");
			try {
				byte[] bytes = Files.readAllBytes(Paths.get(file.getAbsolutePath()));
				String extracted = extractText(file, bytes);
				if (extracted != null && !extracted.isBlank()) {
					if (extracted.length() > budget) {
						out.append(extracted, 0, budget).append("\n…(truncated)\n");
						budget = 0;
					} else {
						out.append(extracted).append('\n');
						budget -= extracted.length();
					}
				} else {
					out.append("(Binary or non-text file: ")
							.append(file.getContentType() == null ? file.getKind() : file.getContentType())
							.append(", ")
							.append(file.getSizeBytes())
							.append(" bytes)\n");
				}
			} catch (Exception ex) {
				out.append("(Could not read file contents)\n");
			}
		}
		return out.toString().trim();
	}

	private void deletePhysical(UploadedFile file) {
		try {
			Path path = Paths.get(file.getAbsolutePath());
			Files.deleteIfExists(path);
		} catch (Exception ignored) {
			// Best-effort disk cleanup
		}
	}

	public String attachmentSummary(List<UploadedFile> files) {
		if (files == null || files.isEmpty()) {
			return "";
		}
		String names = String.join(", ", files.stream().map(UploadedFile::getOriginalName).toList());
		return "[Attachments: " + names + "]";
	}

	private void ensureTextPart(List<Map<String, Object>> parts, StringBuilder textBlock) {
		if (textBlock.isEmpty()) {
			return;
		}
		boolean hasText = parts.stream().anyMatch(part -> "text".equals(part.get("type")));
		if (hasText) {
			for (Map<String, Object> part : parts) {
				if ("text".equals(part.get("type"))) {
					part.put("text", textBlock.toString());
					break;
				}
			}
		} else {
			Map<String, Object> textPart = new LinkedHashMap<>();
			textPart.put("type", "text");
			textPart.put("text", textBlock.toString());
			parts.add(0, textPart);
		}
		textBlock.setLength(0);
	}

	private String extractText(UploadedFile file, byte[] bytes) throws IOException {
		String contentType = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
		String name = file.getOriginalName().toLowerCase(Locale.ROOT);

		if (contentType.contains("pdf") || name.endsWith(".pdf")) {
			try (PDDocument document = Loader.loadPDF(bytes)) {
				PDFTextStripper stripper = new PDFTextStripper();
				String text = stripper.getText(document);
				return trimText(text);
			}
		}

		if (contentType.startsWith("text/")
				|| name.endsWith(".txt")
				|| name.endsWith(".md")
				|| name.endsWith(".csv")
				|| name.endsWith(".json")
				|| name.endsWith(".xml")
				|| name.endsWith(".html")
				|| name.endsWith(".log")
				|| name.endsWith(".yml")
				|| name.endsWith(".yaml")) {
			return trimText(decodeUtf8(bytes));
		}

		// Best-effort UTF-8 for unknown docs that are actually text.
		String decoded = decodeUtf8(bytes);
		if (looksLikeText(decoded)) {
			return trimText(decoded);
		}
		return null;
	}

	private String decodeUtf8(byte[] bytes) {
		CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
				.onMalformedInput(CodingErrorAction.REPLACE)
				.onUnmappableCharacter(CodingErrorAction.REPLACE);
		try {
			return decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString();
		} catch (Exception ex) {
			return new String(bytes, StandardCharsets.UTF_8);
		}
	}

	private boolean looksLikeText(String value) {
		if (value == null || value.isBlank()) {
			return false;
		}
		int sample = Math.min(value.length(), 2000);
		int weird = 0;
		for (int i = 0; i < sample; i++) {
			char c = value.charAt(i);
			if (c == '\uFFFD' || (c < 9) || (c > 14 && c < 32 && c != '\n' && c != '\r' && c != '\t')) {
				weird++;
			}
		}
		return weird < sample * 0.05;
	}

	private String trimText(String text) {
		if (text == null) {
			return "";
		}
		String normalized = text.replace("\u0000", "").trim();
		if (normalized.length() <= MAX_TEXT_CHARS) {
			return normalized;
		}
		return normalized.substring(0, MAX_TEXT_CHARS) + "\n…[truncated]";
	}

	private String audioFormat(UploadedFile file) {
		String name = file.getOriginalName().toLowerCase(Locale.ROOT);
		if (name.endsWith(".wav")) return "wav";
		if (name.endsWith(".mp3")) return "mp3";
		if (name.endsWith(".m4a")) return "mp4";
		if (name.endsWith(".ogg")) return "ogg";
		if (name.endsWith(".webm")) return "webm";
		String type = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
		if (type.contains("wav")) return "wav";
		if (type.contains("mpeg") || type.contains("mp3")) return "mp3";
		return "wav";
	}

	private String detectKind(String contentType, String extension) {
		String type = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
		// Prefer MIME so audio/webm is never treated as video and video/webm is not audio.
		if (type.startsWith("image/")) {
			return "image";
		}
		if (type.startsWith("audio/")) {
			return "audio";
		}
		if (type.startsWith("video/")) {
			return "video";
		}
		if (Set.of("png", "jpg", "jpeg", "gif", "webp", "bmp", "heic", "heif").contains(extension)) {
			return "image";
		}
		if (Set.of("mp3", "wav", "m4a", "ogg", "oga", "flac", "aac", "opus", "aiff", "wma", "weba").contains(extension)) {
			return "audio";
		}
		if (Set.of("mp4", "mov", "mkv", "avi", "m4v", "ogv", "webm", "mpeg", "mpg", "3gp").contains(extension)) {
			return "video";
		}
		if (type.contains("pdf")
				|| type.startsWith("text/")
				|| type.contains("word")
				|| type.contains("sheet")
				|| type.contains("presentation")
				|| Set.of("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv", "json").contains(extension)) {
			return "document";
		}
		return "other";
	}

	private String guessContentType(String filename) {
		String ext = extensionOf(filename);
		return switch (ext) {
			case "png" -> "image/png";
			case "jpg", "jpeg" -> "image/jpeg";
			case "gif" -> "image/gif";
			case "webp" -> "image/webp";
			case "pdf" -> "application/pdf";
			case "txt", "md", "log" -> "text/plain";
			case "csv" -> "text/csv";
			case "json" -> "application/json";
			case "mp3" -> "audio/mpeg";
			case "wav" -> "audio/wav";
			case "mp4" -> "video/mp4";
			case "webm" -> "video/webm";
			default -> MediaType.APPLICATION_OCTET_STREAM_VALUE;
		};
	}

	private String sanitizeFilename(String name) {
		if (name == null || name.isBlank()) {
			return "file";
		}
		String cleaned = Paths.get(name).getFileName().toString().replaceAll("[\\\\/\\x00]", "_").trim();
		return cleaned.isBlank() ? "file" : cleaned;
	}

	private String extensionOf(String filename) {
		int dot = filename.lastIndexOf('.');
		if (dot < 0 || dot == filename.length() - 1) {
			return "";
		}
		return filename.substring(dot + 1).toLowerCase(Locale.ROOT);
	}

	private String safeMime(String contentType, String fallback) {
		return contentType == null || contentType.isBlank() ? fallback : contentType;
	}

	public FileResponse toResponse(UploadedFile file) {
		return FileResponse.builder()
				.id(file.getId())
				.originalName(file.getOriginalName())
				.contentType(file.getContentType())
				.sizeBytes(file.getSizeBytes())
				.kind(file.getKind())
				.projectId(file.getProjectId())
				.url("/api/files/" + file.getId())
				.build();
	}

	public InputStream openStream(UploadedFile file) throws IOException {
		return Files.newInputStream(Paths.get(file.getAbsolutePath()));
	}
}
