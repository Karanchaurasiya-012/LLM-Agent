package com.chatgptclone.backend.service;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import com.chatgptclone.backend.dto.AttachmentResponse;
import com.chatgptclone.backend.dto.ChatEditResendRequest;
import com.chatgptclone.backend.dto.ChatRegenerateRequest;
import com.chatgptclone.backend.dto.ChatStreamRequest;
import com.chatgptclone.backend.dto.ConversationResponse;
import com.chatgptclone.backend.dto.MessageResponse;
import com.chatgptclone.backend.dto.ProviderModelResponse;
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
public class ChatService {

	private static final int MAX_CONTEXT_MESSAGES = 40;

	private final ConversationRepository conversationRepository;
	private final ChatMessageRepository chatMessageRepository;
	private final CustomModelRepository customModelRepository;
	private final LlmProxyService llmProxyService;
	private final FileStorageService fileStorageService;
	private final ProjectService projectService;
	private final UsageService usageService;
	private final MemoryService memoryService;
	private final RagService ragService;

	public ChatService(
			ConversationRepository conversationRepository,
			ChatMessageRepository chatMessageRepository,
			CustomModelRepository customModelRepository,
			LlmProxyService llmProxyService,
			FileStorageService fileStorageService,
			ProjectService projectService,
			UsageService usageService,
			MemoryService memoryService,
			RagService ragService
	) {
		this.conversationRepository = conversationRepository;
		this.chatMessageRepository = chatMessageRepository;
		this.customModelRepository = customModelRepository;
		this.llmProxyService = llmProxyService;
		this.fileStorageService = fileStorageService;
		this.projectService = projectService;
		this.usageService = usageService;
		this.memoryService = memoryService;
		this.ragService = ragService;
	}

	public List<ConversationResponse> listConversations(User user) {
		return conversationRepository.findByUserIdOrderByUpdatedAtDesc(user.getId()).stream()
				.map(this::toConversationSummary)
				.toList();
	}

	public ConversationResponse getConversation(User user, String id) {
		Conversation conversation = requireConversation(user, id);
		List<MessageResponse> messages = chatMessageRepository
				.findByConversationIdAndUserIdOrderByCreatedAtAsc(id, user.getId())
				.stream()
				.map(this::toMessage)
				.toList();
		return toConversation(conversation, messages);
	}

	public ConversationResponse createConversation(User user, String customModelId, String modelName) {
		return createConversation(user, customModelId, modelName, null, null);
	}

	public ConversationResponse createConversation(
			User user,
			String customModelId,
			String modelName,
			String title
	) {
		return createConversation(user, customModelId, modelName, title, null);
	}

	public ConversationResponse createConversation(
			User user,
			String customModelId,
			String modelName,
			String title,
			String projectId
	) {
		CustomModel customModel = requireCustomModel(user, customModelId);
		String resolvedProjectId = resolveProjectId(user, projectId);
		String resolvedTitle = title == null || title.isBlank() ? "New chat" : buildTitle(title);
		Conversation conversation = Conversation.builder()
				.userId(user.getId())
				.projectId(resolvedProjectId)
				.title(resolvedTitle)
				.customModelId(customModel.getId())
				.providerName(customModel.getName())
				.modelName(modelName == null || modelName.isBlank() ? null : modelName.trim())
				.build();
		return toConversationSummary(conversationRepository.save(conversation));
	}

	public void deleteConversation(User user, String id) {
		Conversation conversation = requireConversation(user, id);
		chatMessageRepository.deleteByConversationIdAndUserId(id, user.getId());
		conversationRepository.delete(conversation);
	}

	public ConversationResponse renameConversation(User user, String id, String title) {
		Conversation conversation = requireConversation(user, id);
		String nextTitle = buildTitle(title == null ? "" : title);
		if (nextTitle.isBlank()) {
			throw new BadRequestException("Title is required");
		}
		conversation.setTitle(nextTitle);
		return toConversationSummary(conversationRepository.save(conversation));
	}

	public List<ProviderModelResponse> listProviderModels(User user, String customModelId) {
		CustomModel customModel = requireCustomModel(user, customModelId);
		return llmProxyService.listProviderModels(customModel);
	}

	/**
	 * Re-run the model for an existing assistant turn: delete that assistant message
	 * (and anything after it), then stream a replacement without adding a new user message.
	 */
	public StreamingResponseBody regenerate(User user, ChatRegenerateRequest request) {
		CustomModel customModel = requireCustomModel(user, request.getCustomModelId());
		Conversation conversation = requireConversation(user, request.getConversationId());

		List<ChatMessage> history = chatMessageRepository
				.findByConversationIdAndUserIdOrderByCreatedAtAsc(conversation.getId(), user.getId());
		if (history.isEmpty()) {
			throw new BadRequestException("Nothing to regenerate");
		}

		int assistantIndex = -1;
		if (request.getAssistantMessageId() != null && !request.getAssistantMessageId().isBlank()) {
			for (int i = 0; i < history.size(); i++) {
				ChatMessage msg = history.get(i);
				if (msg.getId().equals(request.getAssistantMessageId()) && "assistant".equals(msg.getRole())) {
					assistantIndex = i;
					break;
				}
			}
			if (assistantIndex < 0) {
				throw new NotFoundException("Assistant message not found");
			}
		} else {
			for (int i = history.size() - 1; i >= 0; i--) {
				if ("assistant".equals(history.get(i).getRole())) {
					assistantIndex = i;
					break;
				}
			}
			if (assistantIndex < 0) {
				throw new BadRequestException("No assistant message to regenerate");
			}
		}

		if (assistantIndex == 0 || !"user".equals(history.get(assistantIndex - 1).getRole())) {
			throw new BadRequestException("Can only regenerate a reply that follows a user message");
		}

		List<ChatMessage> toDelete = history.subList(assistantIndex, history.size());
		chatMessageRepository.deleteAll(toDelete);

		List<ChatMessage> context = new ArrayList<>(history.subList(0, assistantIndex));
		ChatMessage lastUser = context.get(context.size() - 1);

		conversation.setCustomModelId(customModel.getId());
		conversation.setProviderName(customModel.getName());
		conversation.setModelName(request.getModel().trim());
		conversation = conversationRepository.save(conversation);

		List<UploadedFile> attachments = List.of();
		if (lastUser.getAttachments() != null && !lastUser.getAttachments().isEmpty()) {
			List<String> ids = lastUser.getAttachments().stream()
					.map(MessageAttachment::getId)
					.filter(id -> id != null && !id.isBlank())
					.toList();
			attachments = fileStorageService.requireOwnedAll(user, ids);
		}

		List<Map<String, Object>> providerMessages = toProviderMessages(
				user,
				customModel,
				context,
				attachments,
				lastUser.getContent() == null ? "" : lastUser.getContent(),
				conversation.getProjectId()
		);

		Conversation conversationRef = conversation;
		User userRef = user;
		String modelName = request.getModel().trim();

		return outputStream -> {
			StringBuilder assistant = new StringBuilder();
			boolean[] clientOpen = { true };

			try {
				Map<String, Object> meta = new LinkedHashMap<>();
				meta.put("conversationId", conversationRef.getId());
				meta.put("userMessageId", lastUser.getId());
				meta.put("title", conversationRef.getTitle());
				meta.put("model", modelName);
				meta.put("customModelId", customModel.getId());
				llmProxyService.writeSse(outputStream, "meta", meta);

				llmProxyService.streamChatCompletion(
						customModel,
						modelName,
						providerMessages,
						token -> {
							assistant.append(token);
							if (!clientOpen[0]) {
								return;
							}
							try {
								llmProxyService.writeSse(outputStream, "token", Map.of("content", token));
							} catch (IOException ex) {
								clientOpen[0] = false;
							}
						},
						() -> {
						}
				);

				finishAssistantStream(
						outputStream,
						clientOpen[0],
						conversationRef,
						userRef,
						providerMessages,
						assistant.toString()
				);
			} catch (Exception ex) {
				String assistantContent = assistant.toString();
				if (!assistantContent.isBlank()) {
					finishAssistantStream(
						outputStream,
						clientOpen[0],
						conversationRef,
						userRef,
						providerMessages,
						assistantContent
					);
				} else if (clientOpen[0]) {
					String message = ex.getMessage() == null ? "Regenerate failed" : ex.getMessage();
					try {
						llmProxyService.writeSse(outputStream, "error", Map.of("message", message));
					} catch (IOException ignored) {
						// client likely disconnected
					}
				}
			} finally {
				try {
					outputStream.flush();
				} catch (IOException ignored) {
					// ignore
				}
			}
		};
	}

	/**
	 * Edit a user message (typically the latest), drop everything after it,
	 * update content, and re-stream a new assistant reply.
	 */
	public StreamingResponseBody editResend(User user, ChatEditResendRequest request) {
		CustomModel customModel = requireCustomModel(user, request.getCustomModelId());
		Conversation conversation = requireConversation(user, request.getConversationId());
		String nextContent = request.getContent() == null ? "" : request.getContent().trim();
		if (nextContent.isEmpty()) {
			throw new BadRequestException("Message is required");
		}

		List<ChatMessage> history = chatMessageRepository
				.findByConversationIdAndUserIdOrderByCreatedAtAsc(conversation.getId(), user.getId());
		if (history.isEmpty()) {
			throw new BadRequestException("Nothing to edit");
		}

		int userIndex = -1;
		for (int i = 0; i < history.size(); i++) {
			ChatMessage msg = history.get(i);
			if (msg.getId().equals(request.getUserMessageId()) && "user".equals(msg.getRole())) {
				userIndex = i;
				break;
			}
		}
		if (userIndex < 0) {
			throw new NotFoundException("User message not found");
		}

		// Only the latest user turn can be edited (keeps history consistent).
		int lastUserIndex = -1;
		for (int i = history.size() - 1; i >= 0; i--) {
			if ("user".equals(history.get(i).getRole())) {
				lastUserIndex = i;
				break;
			}
		}
		if (userIndex != lastUserIndex) {
			throw new BadRequestException("Only the latest user message can be edited");
		}

		if (userIndex + 1 < history.size()) {
			chatMessageRepository.deleteAll(history.subList(userIndex + 1, history.size()));
		}

		ChatMessage userMessage = history.get(userIndex);
		userMessage.setContent(nextContent);
		userMessage = chatMessageRepository.save(userMessage);

		if ("New chat".equals(conversation.getTitle()) || conversation.getTitle() == null
				|| conversation.getTitle().isBlank()) {
			conversation.setTitle(buildTitle(nextContent));
		}
		conversation.setCustomModelId(customModel.getId());
		conversation.setProviderName(customModel.getName());
		conversation.setModelName(request.getModel().trim());
		conversation = conversationRepository.save(conversation);

		List<ChatMessage> context = new ArrayList<>(history.subList(0, userIndex));
		context.add(userMessage);

		List<UploadedFile> attachments = List.of();
		if (userMessage.getAttachments() != null && !userMessage.getAttachments().isEmpty()) {
			List<String> ids = userMessage.getAttachments().stream()
					.map(MessageAttachment::getId)
					.filter(id -> id != null && !id.isBlank())
					.toList();
			attachments = fileStorageService.requireOwnedAll(user, ids);
		}

		List<Map<String, Object>> providerMessages = toProviderMessages(
				user,
				customModel,
				context,
				attachments,
				nextContent,
				conversation.getProjectId()
		);

		Conversation conversationRef = conversation;
		ChatMessage userMessageRef = userMessage;
		User userRef = user;
		String modelName = request.getModel().trim();

		return outputStream -> {
			StringBuilder assistant = new StringBuilder();
			boolean[] clientOpen = { true };

			try {
				Map<String, Object> meta = new LinkedHashMap<>();
				meta.put("conversationId", conversationRef.getId());
				meta.put("userMessageId", userMessageRef.getId());
				meta.put("title", conversationRef.getTitle());
				meta.put("model", modelName);
				meta.put("customModelId", customModel.getId());
				llmProxyService.writeSse(outputStream, "meta", meta);

				llmProxyService.streamChatCompletion(
						customModel,
						modelName,
						providerMessages,
						token -> {
							assistant.append(token);
							if (!clientOpen[0]) {
								return;
							}
							try {
								llmProxyService.writeSse(outputStream, "token", Map.of("content", token));
							} catch (IOException ex) {
								clientOpen[0] = false;
							}
						},
						() -> {
						}
				);

				finishAssistantStream(
						outputStream,
						clientOpen[0],
						conversationRef,
						userRef,
						providerMessages,
						assistant.toString()
				);
			} catch (Exception ex) {
				String assistantContent = assistant.toString();
				if (!assistantContent.isBlank()) {
					finishAssistantStream(
						outputStream,
						clientOpen[0],
						conversationRef,
						userRef,
						providerMessages,
						assistantContent
					);
				} else if (clientOpen[0]) {
					String message = ex.getMessage() == null ? "Edit and resend failed" : ex.getMessage();
					try {
						llmProxyService.writeSse(outputStream, "error", Map.of("message", message));
					} catch (IOException ignored) {
						// client likely disconnected
					}
				}
			} finally {
				try {
					outputStream.flush();
				} catch (IOException ignored) {
					// ignore
				}
			}
		};
	}

	public String exportMarkdown(User user, String conversationId) {
		Conversation conversation = requireConversation(user, conversationId);
		List<ChatMessage> history = chatMessageRepository
				.findByConversationIdAndUserIdOrderByCreatedAtAsc(conversation.getId(), user.getId());

		String title = conversation.getTitle() == null || conversation.getTitle().isBlank()
				? "Chat"
				: conversation.getTitle().trim();

		StringBuilder md = new StringBuilder();
		md.append("# ").append(escapeMarkdownHeading(title)).append("\n\n");
		if (conversation.getModelName() != null && !conversation.getModelName().isBlank()) {
			md.append("_Model: ").append(conversation.getModelName().trim()).append("_\n\n");
		}

		for (ChatMessage message : history) {
			String role = "assistant".equals(message.getRole()) ? "Assistant" : "You";
			md.append("## ").append(role).append("\n\n");
			String content = message.getContent() == null ? "" : message.getContent().trim();
			if (!content.isEmpty()) {
				md.append(content).append("\n\n");
			}
			if (message.getAttachments() != null && !message.getAttachments().isEmpty()) {
				md.append("Attachments:\n");
				for (MessageAttachment attachment : message.getAttachments()) {
					String name = attachment.getOriginalName() == null
							? "file"
							: attachment.getOriginalName();
					md.append("- ").append(name).append("\n");
				}
				md.append("\n");
			}
		}

		return md.toString().trim() + "\n";
	}

	private static String escapeMarkdownHeading(String value) {
		return value.replace("\n", " ").replace("#", "");
	}

	public StreamingResponseBody streamChat(User user, ChatStreamRequest request) {
		CustomModel customModel = requireCustomModel(user, request.getCustomModelId());
		String content = request.getContent() == null ? "" : request.getContent().trim();
		List<String> attachmentIds = request.getAttachmentIds() == null
				? List.of()
				: request.getAttachmentIds().stream().filter(id -> id != null && !id.isBlank()).distinct().toList();
		List<UploadedFile> attachments = fileStorageService.requireOwnedAll(user, attachmentIds);

		if (content.isEmpty() && attachments.isEmpty()) {
			throw new BadRequestException("Message or attachment is required");
		}

		String titleSource = !content.isEmpty()
				? content
				: fileStorageService.attachmentSummary(attachments).replace("[Attachments: ", "").replace("]", "");

		Conversation conversation;
		if (request.getConversationId() == null || request.getConversationId().isBlank()) {
			conversation = Conversation.builder()
					.userId(user.getId())
					.projectId(resolveProjectId(user, request.getProjectId()))
					.title(buildTitle(titleSource))
					.customModelId(customModel.getId())
					.providerName(customModel.getName())
					.modelName(request.getModel().trim())
					.build();
			conversation = conversationRepository.save(conversation);
		} else {
			conversation = requireConversation(user, request.getConversationId());
			conversation.setCustomModelId(customModel.getId());
			conversation.setProviderName(customModel.getName());
			conversation.setModelName(request.getModel().trim());
			if ("New chat".equals(conversation.getTitle())) {
				conversation.setTitle(buildTitle(titleSource));
			}
			conversation = conversationRepository.save(conversation);
		}

		// Keep message body as typed text only — attachment chips render from attachments[].
		ChatMessage userMessage = chatMessageRepository.save(ChatMessage.builder()
				.conversationId(conversation.getId())
				.userId(user.getId())
				.role("user")
				.content(content)
				.attachments(fileStorageService.toMessageAttachments(attachments))
				.build());

		List<ChatMessage> history = chatMessageRepository
				.findByConversationIdAndUserIdOrderByCreatedAtAsc(conversation.getId(), user.getId());
		List<Map<String, Object>> providerMessages = toProviderMessages(
				user,
				customModel,
				history,
				attachments,
				content,
				conversation.getProjectId()
		);

		Conversation conversationRef = conversation;
		User userRef = user;

		return outputStream -> {
			StringBuilder assistant = new StringBuilder();
			boolean[] clientOpen = { true };

			try {
				Map<String, Object> meta = new LinkedHashMap<>();
				meta.put("conversationId", conversationRef.getId());
				meta.put("userMessageId", userMessage.getId());
				meta.put("title", conversationRef.getTitle());
				meta.put("model", request.getModel().trim());
				meta.put("customModelId", customModel.getId());
				llmProxyService.writeSse(outputStream, "meta", meta);

				llmProxyService.streamChatCompletion(
						customModel,
						request.getModel().trim(),
						providerMessages,
						token -> {
							assistant.append(token);
							if (!clientOpen[0]) {
								return;
							}
							try {
								llmProxyService.writeSse(outputStream, "token", Map.of("content", token));
							} catch (IOException ex) {
								// User clicked New chat / Stop / navigated away — keep generating and save at end.
								clientOpen[0] = false;
							}
						},
						() -> {
						}
				);

				finishAssistantStream(
						outputStream,
						clientOpen[0],
						conversationRef,
						userRef,
						providerMessages,
						assistant.toString()
				);
			} catch (Exception ex) {
				String assistantContent = assistant.toString();
				// Model already streamed tokens — never surface a hard failure to the UI.
				if (!assistantContent.isBlank()) {
					finishAssistantStream(
						outputStream,
						clientOpen[0],
						conversationRef,
						userRef,
						providerMessages,
						assistantContent
					);
				} else if (clientOpen[0]) {
					String message = ex.getMessage() == null ? "Chat failed" : ex.getMessage();
					try {
						llmProxyService.writeSse(outputStream, "error", Map.of("message", message));
					} catch (IOException ignored) {
						// client likely disconnected
					}
				}
			} finally {
				try {
					outputStream.flush();
				} catch (IOException ignored) {
					// ignore
				}
			}
		};
	}

	private void finishAssistantStream(
			OutputStream outputStream,
			boolean clientOpen,
			Conversation conversationRef,
			User user,
			List<Map<String, Object>> providerMessages,
			String assistantContent
	) {
		if (assistantContent == null || assistantContent.isBlank()) {
			return;
		}

		String userId = user.getId();
		String assistantMessageId = "local-" + System.currentTimeMillis();
		try {
			ChatMessage assistantMessage = chatMessageRepository.save(ChatMessage.builder()
					.conversationId(conversationRef.getId())
					.userId(userId)
					.role("assistant")
					.content(assistantContent)
					.build());
			assistantMessageId = assistantMessage.getId();
			conversationRepository.save(conversationRef);
		} catch (Exception saveEx) {
			// Mongo hiccup after a good model reply — still complete the stream for the user.
		}

		try {
			long promptTokens = UsageService.estimateTokens(stringifyMessages(providerMessages));
			long completionTokens = UsageService.estimateTokens(assistantContent);
			// Never drop a completed reply: if prompt stringify is empty, still count completion.
			if (promptTokens <= 0 && completionTokens > 0) {
				promptTokens = 1;
			}
			usageService.recordChatUsage(user, promptTokens, completionTokens);
		} catch (Exception usageEx) {
			// usage tracking must never break chat
			org.slf4j.LoggerFactory.getLogger(ChatService.class)
					.error("Usage tracking failed for user {}: {}", user.getId(), usageEx.getMessage(), usageEx);
		}

		if (!clientOpen) {
			return;
		}

		Map<String, Object> done = new LinkedHashMap<>();
		done.put("conversationId", conversationRef.getId());
		done.put("assistantMessageId", assistantMessageId);
		done.put("content", assistantContent);
		try {
			llmProxyService.writeSse(outputStream, "done", done);
		} catch (IOException ignored) {
			// client already gone
		}
	}

	private static String stringifyMessages(List<Map<String, Object>> providerMessages) {
		if (providerMessages == null || providerMessages.isEmpty()) {
			return "";
		}
		StringBuilder sb = new StringBuilder();
		for (Map<String, Object> message : providerMessages) {
			appendContent(sb, message.get("content"));
			sb.append('\n');
		}
		return sb.toString();
	}

	@SuppressWarnings("unchecked")
	private static void appendContent(StringBuilder sb, Object content) {
		if (content == null) {
			return;
		}
		if (content instanceof String text) {
			sb.append(text);
			return;
		}
		if (content instanceof List<?> parts) {
			for (Object part : parts) {
				if (part instanceof String text) {
					sb.append(text);
				} else if (part instanceof Map<?, ?> map) {
					Object text = map.get("text");
					if (text != null) {
						sb.append(text);
					}
				}
			}
			return;
		}
		sb.append(content);
	}

	private List<Map<String, Object>> toProviderMessages(
			User user,
			CustomModel customModel,
			List<ChatMessage> history,
			List<UploadedFile> currentAttachments,
			String currentText,
			String projectId
	) {
		List<ChatMessage> trimmed = history;
		if (history.size() > MAX_CONTEXT_MESSAGES) {
			trimmed = history.subList(history.size() - MAX_CONTEXT_MESSAGES, history.size());
		}

		List<Map<String, Object>> messages = new ArrayList<>();

		List<String> memoryLines = memoryService.listActiveMemoryLines(user);
		String memoryContext = memoryService.buildSystemContextFromLines(memoryLines);
		if (memoryContext != null && !memoryContext.isBlank()) {
			Map<String, Object> memorySystem = new LinkedHashMap<>();
			memorySystem.put("role", "system");
			memorySystem.put("content", memoryContext);
			messages.add(memorySystem);
		}

		String projectContext = ragService.buildProjectRagContext(
				user,
				projectId,
				currentText,
				customModel
		);
		if (projectContext != null && !projectContext.isBlank()) {
			Map<String, Object> system = new LinkedHashMap<>();
			system.put("role", "system");
			system.put("content", projectContext);
			messages.add(system);
		}

		// Extra safety for models that ignore system role: remind on the last user turn
		// only in the provider payload (not saved to chat history).
		String memoryPrefix = memoryService.buildUserTurnPrefixFromLines(memoryLines);

		for (int i = 0; i < trimmed.size(); i++) {
			ChatMessage message = trimmed.get(i);
			boolean isLast = i == trimmed.size() - 1;
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("role", message.getRole());
			if (isLast && "user".equals(message.getRole()) && currentAttachments != null && !currentAttachments.isEmpty()) {
				Object multimodal = fileStorageService.buildUserContent(currentText, currentAttachments);
				item.put("content", prependMemoryToContent(memoryPrefix, multimodal, currentText));
			} else if (isLast && "user".equals(message.getRole()) && memoryPrefix != null) {
				String body = message.getContent() == null ? "" : message.getContent();
				item.put("content", memoryPrefix + body);
			} else {
				item.put("content", message.getContent());
			}
			messages.add(item);
		}
		return messages;
	}

	private static Object prependMemoryToContent(String memoryPrefix, Object content, String plainText) {
		if (memoryPrefix == null || memoryPrefix.isBlank()) {
			return content;
		}
		if (content instanceof String text) {
			return memoryPrefix + text;
		}
		if (content instanceof List<?> parts) {
			List<Object> next = new ArrayList<>(parts.size() + 1);
			Map<String, Object> prefixPart = new LinkedHashMap<>();
			prefixPart.put("type", "text");
			prefixPart.put("text", memoryPrefix + (plainText == null ? "" : plainText));
			next.add(prefixPart);
			for (Object part : parts) {
				if (part instanceof Map<?, ?> map) {
					Object type = map.get("type");
					if ("text".equals(type)) {
						continue; // replaced by prefixed text above
					}
				}
				next.add(part);
			}
			return next;
		}
		return memoryPrefix + (plainText == null ? "" : plainText);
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

		// Stale conversation/prefs IDs are common for invite users — fall back to a
		// provider they can actually use (same set as GET /api/models).
		List<CustomModel> accessible = listAccessibleCustomModels(user);
		if (!accessible.isEmpty()) {
			return accessible.get(0);
		}

		throw new NotFoundException(
				user != null && !user.isAdmin()
						? "No model assigned to your account. Ask your admin to assign one."
						: "Custom model not found"
		);
	}

	private boolean canAccessCustomModel(User user, CustomModel model) {
		if (user == null || model == null || model.getUserId() == null) {
			return false;
		}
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
		if (user == null) {
			return List.of();
		}
		if (user.isAdmin()) {
			return customModelRepository.findByUserIdOrderByCreatedAtDesc(user.getId());
		}
		String ownerAdminId = user.getOwnerAdminId();
		if (ownerAdminId == null || ownerAdminId.isBlank()) {
			return List.of();
		}
		List<CustomModel> adminModels =
				customModelRepository.findByUserIdOrderByCreatedAtDesc(ownerAdminId);
		List<String> allowed = user.effectiveAllowedCustomModelIds();
		if (allowed.isEmpty()) {
			return adminModels;
		}
		return adminModels.stream()
				.filter(model -> allowed.contains(model.getId()))
				.toList();
	}

	private Conversation requireConversation(User user, String id) {
		return conversationRepository.findByIdAndUserId(id, user.getId())
				.orElseThrow(() -> new NotFoundException("Conversation not found"));
	}

	private String buildTitle(String content) {
		String compact = content.trim().replaceAll("\\s+", " ");
		if (compact.length() <= 48) {
			return compact;
		}
		return compact.substring(0, 48).trim() + "…";
	}

	private ConversationResponse toConversationSummary(Conversation conversation) {
		return toConversation(conversation, null);
	}

	private ConversationResponse toConversation(Conversation conversation, List<MessageResponse> messages) {
		return ConversationResponse.builder()
				.id(conversation.getId())
				.title(conversation.getTitle())
				.projectId(conversation.getProjectId())
				.customModelId(conversation.getCustomModelId())
				.providerName(conversation.getProviderName())
				.modelName(conversation.getModelName())
				.createdAt(conversation.getCreatedAt())
				.updatedAt(conversation.getUpdatedAt())
				.messages(messages)
				.build();
	}

	private MessageResponse toMessage(ChatMessage message) {
		List<AttachmentResponse> attachments = List.of();
		if (message.getAttachments() != null && !message.getAttachments().isEmpty()) {
			attachments = message.getAttachments().stream()
					.map(this::toAttachment)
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

	private AttachmentResponse toAttachment(MessageAttachment attachment) {
		return AttachmentResponse.builder()
				.id(attachment.getId())
				.originalName(attachment.getOriginalName())
				.contentType(attachment.getContentType())
				.sizeBytes(attachment.getSizeBytes())
				.kind(attachment.getKind())
				.url("/api/files/" + attachment.getId())
				.build();
	}
}
