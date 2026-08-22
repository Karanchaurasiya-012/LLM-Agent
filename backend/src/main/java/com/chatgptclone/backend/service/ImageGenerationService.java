package com.chatgptclone.backend.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.stereotype.Service;

import com.chatgptclone.backend.dto.AttachmentResponse;
import com.chatgptclone.backend.dto.ImageGenerateRequest;
import com.chatgptclone.backend.dto.ImageGenerateResponse;
import com.chatgptclone.backend.dto.MessageResponse;
import com.chatgptclone.backend.exception.BadRequestException;
import com.chatgptclone.backend.exception.NotFoundException;
import com.chatgptclone.backend.model.ChatMessage;
import com.chatgptclone.backend.model.Conversation;
import com.chatgptclone.backend.model.CustomModel;
import com.chatgptclone.backend.model.MessageAttachment;
import com.chatgptclone.backend.model.UploadedFile;
import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.repository.ChatMessageRepository;
import com.chatgptclone.backend.repository.ConversationRepository;
import com.chatgptclone.backend.repository.CustomModelRepository;

@Service
public class ImageGenerationService {

	private static final Set<String> ALLOWED_SIZES = Set.of(
			"256x256",
			"512x512",
			"1024x1024",
			"1792x1024",
			"1024x1792",
			"1024x1536",
			"1536x1024"
	);

	private final CustomModelRepository customModelRepository;
	private final ConversationRepository conversationRepository;
	private final ChatMessageRepository chatMessageRepository;
	private final LlmProxyService llmProxyService;
	private final FileStorageService fileStorageService;
	private final ProjectService projectService;
	private final UsageService usageService;

	public ImageGenerationService(
			CustomModelRepository customModelRepository,
			ConversationRepository conversationRepository,
			ChatMessageRepository chatMessageRepository,
			LlmProxyService llmProxyService,
			FileStorageService fileStorageService,
			ProjectService projectService,
			UsageService usageService
	) {
		this.customModelRepository = customModelRepository;
		this.conversationRepository = conversationRepository;
		this.chatMessageRepository = chatMessageRepository;
		this.llmProxyService = llmProxyService;
		this.fileStorageService = fileStorageService;
		this.projectService = projectService;
		this.usageService = usageService;
	}

	public ImageGenerateResponse generate(User user, ImageGenerateRequest request) {
		String prompt = request.getPrompt() == null ? "" : request.getPrompt().trim();
		if (prompt.isEmpty()) {
			throw new BadRequestException("Prompt is required");
		}

		String size = normalizeSize(request.getSize());
		CustomModel customModel = requireCustomModel(user, request.getCustomModelId());
		String modelName = request.getModel() == null ? "" : request.getModel().trim();
		if (modelName.isEmpty()) {
			throw new BadRequestException("Model is required");
		}

		// Validate conversation ownership before spending a provider call.
		if (request.getConversationId() != null && !request.getConversationId().isBlank()) {
			conversationRepository
					.findByIdAndUserId(request.getConversationId().trim(), user.getId())
					.orElseThrow(() -> new NotFoundException("Conversation not found"));
		}
		resolveProjectId(user, request.getProjectId());

		// Call provider before writing chat history — failed gens should not leave orphan turns.
		List<LlmProxyService.GeneratedImage> generated = llmProxyService.generateImages(
				customModel,
				modelName,
				prompt,
				size
		);
		if (generated == null || generated.isEmpty()) {
			throw new BadRequestException("No image was generated");
		}

		Conversation conversation = resolveConversation(user, request, customModel, modelName, prompt);

		List<UploadedFile> stored = new ArrayList<>();
		for (LlmProxyService.GeneratedImage image : generated) {
			stored.add(fileStorageService.storeBytes(
					user,
					image.bytes(),
					image.fileName() == null ? "generated.png" : image.fileName(),
					image.contentType(),
					conversation.getProjectId()
			));
		}

		ChatMessage userMessage = chatMessageRepository.save(ChatMessage.builder()
				.conversationId(conversation.getId())
				.userId(user.getId())
				.role("user")
				.content(prompt)
				.build());

		List<MessageAttachment> attachments = fileStorageService.toMessageAttachments(stored);
		ChatMessage assistantMessage = chatMessageRepository.save(ChatMessage.builder()
				.conversationId(conversation.getId())
				.userId(user.getId())
				.role("assistant")
				.content("Here’s the generated image.")
				.attachments(attachments)
				.build());

		conversation.setCustomModelId(customModel.getId());
		conversation.setProviderName(customModel.getName());
		conversation.setModelName(modelName);
		conversationRepository.save(conversation);

		try {
			long promptTokens = UsageService.estimateTokens(prompt);
			long completionTokens = Math.max(1, stored.stream().mapToLong(UploadedFile::getSizeBytes).sum() / 1024);
			usageService.recordChatUsage(user, promptTokens, completionTokens);
		} catch (Exception ignored) {
			// usage must never break generation
		}

		return ImageGenerateResponse.builder()
				.conversationId(conversation.getId())
				.title(conversation.getTitle())
				.customModelId(customModel.getId())
				.model(modelName)
				.userMessage(toMessage(userMessage))
				.assistantMessage(toMessage(assistantMessage))
				.build();
	}

	private Conversation resolveConversation(
			User user,
			ImageGenerateRequest request,
			CustomModel customModel,
			String modelName,
			String prompt
	) {
		String title = buildTitle(prompt);
		if (request.getConversationId() == null || request.getConversationId().isBlank()) {
			Conversation conversation = Conversation.builder()
					.userId(user.getId())
					.projectId(resolveProjectId(user, request.getProjectId()))
					.title(title)
					.customModelId(customModel.getId())
					.providerName(customModel.getName())
					.modelName(modelName)
					.build();
			return conversationRepository.save(conversation);
		}

		Conversation conversation = conversationRepository
				.findByIdAndUserId(request.getConversationId().trim(), user.getId())
				.orElseThrow(() -> new NotFoundException("Conversation not found"));
		if ("New chat".equals(conversation.getTitle())
				|| conversation.getTitle() == null
				|| conversation.getTitle().isBlank()) {
			conversation.setTitle(title);
		}
		return conversationRepository.save(conversation);
	}

	private String resolveProjectId(User user, String projectId) {
		if (projectId == null || projectId.isBlank()) {
			return null;
		}
		return projectService.requireOwned(user, projectId.trim()).getId();
	}

	private CustomModel requireCustomModel(User user, String customModelId) {
		String requested = customModelId == null ? "" : customModelId.trim();
		if (!requested.isBlank()) {
			CustomModel exact = customModelRepository.findById(requested)
					.filter(model -> canAccessCustomModel(user, model))
					.orElse(null);
			if (exact != null) {
				return exact;
			}
		}

		List<CustomModel> accessible = listAccessibleCustomModels(user);
		if (!accessible.isEmpty()) {
			return accessible.get(0);
		}

		throw new NotFoundException(
				user != null && !user.isAdmin()
						? "No model available. Ask your admin to assign a provider."
						: "Add a custom model in Settings first"
		);
	}

	private boolean canAccessCustomModel(User user, CustomModel model) {
		if (model.getUserId().equals(user.getId())) {
			return true;
		}
		if (user.isAdmin()) {
			return false;
		}
		String ownerAdminId = user.getOwnerAdminId();
		if (ownerAdminId == null || !ownerAdminId.equals(model.getUserId())) {
			return false;
		}
		List<String> allowed = user.effectiveAllowedCustomModelIds();
		return allowed.isEmpty() || allowed.contains(model.getId());
	}

	private List<CustomModel> listAccessibleCustomModels(User user) {
		if (user.isAdmin()) {
			return customModelRepository.findByUserIdOrderByCreatedAtDesc(user.getId());
		}
		String ownerAdminId = user.getOwnerAdminId();
		if (ownerAdminId == null || ownerAdminId.isBlank()) {
			return List.of();
		}
		List<CustomModel> owned = customModelRepository.findByUserIdOrderByCreatedAtDesc(ownerAdminId);
		List<String> allowed = user.effectiveAllowedCustomModelIds();
		if (allowed.isEmpty()) {
			return owned;
		}
		return owned.stream().filter(model -> allowed.contains(model.getId())).toList();
	}

	private static String normalizeSize(String raw) {
		if (raw == null || raw.isBlank()) {
			return "1024x1024";
		}
		String size = raw.trim().toLowerCase(Locale.ROOT);
		if (!ALLOWED_SIZES.contains(size)) {
			throw new BadRequestException(
					"Unsupported size. Use one of: " + String.join(", ", ALLOWED_SIZES)
			);
		}
		return size;
	}

	private static String buildTitle(String prompt) {
		String cleaned = prompt.replace('\n', ' ').trim();
		if (cleaned.length() > 48) {
			cleaned = cleaned.substring(0, 48).trim() + "…";
		}
		return cleaned.isBlank() ? "Image" : cleaned;
	}

	private MessageResponse toMessage(ChatMessage message) {
		List<AttachmentResponse> attachments = List.of();
		if (message.getAttachments() != null && !message.getAttachments().isEmpty()) {
			attachments = message.getAttachments().stream()
					.map(attachment -> AttachmentResponse.builder()
							.id(attachment.getId())
							.originalName(attachment.getOriginalName())
							.contentType(attachment.getContentType())
							.sizeBytes(attachment.getSizeBytes())
							.kind(attachment.getKind())
							.url("/api/files/" + attachment.getId())
							.build())
					.toList();
		}
		return MessageResponse.builder()
				.id(message.getId())
				.role(message.getRole())
				.content(message.getContent())
				.attachments(attachments)
				.createdAt(message.getCreatedAt())
				.build();
	}
}
