package com.chatgptclone.backend.service;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;

import org.springframework.stereotype.Service;

import com.chatgptclone.backend.dto.AttachmentResponse;
import com.chatgptclone.backend.dto.MessageResponse;
import com.chatgptclone.backend.dto.ShareLinkResponse;
import com.chatgptclone.backend.dto.SharedConversationResponse;
import com.chatgptclone.backend.exception.BadRequestException;
import com.chatgptclone.backend.exception.NotFoundException;
import com.chatgptclone.backend.model.ChatMessage;
import com.chatgptclone.backend.model.Conversation;
import com.chatgptclone.backend.model.MessageAttachment;
import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.repository.ChatMessageRepository;
import com.chatgptclone.backend.repository.ConversationRepository;

@Service
public class ShareService {

	private static final SecureRandom RANDOM = new SecureRandom();

	private final ConversationRepository conversationRepository;
	private final ChatMessageRepository chatMessageRepository;

	public ShareService(
			ConversationRepository conversationRepository,
			ChatMessageRepository chatMessageRepository
	) {
		this.conversationRepository = conversationRepository;
		this.chatMessageRepository = chatMessageRepository;
	}

	public ShareLinkResponse getShareStatus(User user, String conversationId) {
		Conversation conversation = requireOwned(user, conversationId);
		return toShareLink(conversation);
	}

	public ShareLinkResponse enableShare(User user, String conversationId, boolean rotate) {
		Conversation conversation = requireOwned(user, conversationId);

		List<ChatMessage> messages = chatMessageRepository
				.findByConversationIdAndUserIdOrderByCreatedAtAsc(conversation.getId(), user.getId());
		if (messages.isEmpty()) {
			throw new BadRequestException("Share a chat after it has at least one message");
		}

		boolean needsToken = rotate
				|| !conversation.isShareEnabled()
				|| conversation.getShareToken() == null
				|| conversation.getShareToken().isBlank();

		if (needsToken) {
			conversation.setShareToken(newToken());
			conversation.setSharedAt(Instant.now());
		} else if (conversation.getSharedAt() == null) {
			conversation.setSharedAt(Instant.now());
		}
		conversation.setShareEnabled(true);

		return toShareLink(conversationRepository.save(conversation));
	}

	public ShareLinkResponse revokeShare(User user, String conversationId) {
		Conversation conversation = requireOwned(user, conversationId);
		conversation.setShareEnabled(false);
		conversation.setShareToken(null);
		conversation.setSharedAt(null);
		return toShareLink(conversationRepository.save(conversation));
	}

	public SharedConversationResponse getPublicSharedConversation(String token) {
		if (token == null || token.isBlank()) {
			throw new NotFoundException("Shared chat not found");
		}

		Conversation conversation = conversationRepository
				.findByShareTokenAndShareEnabledTrue(token.trim())
				.orElseThrow(() -> new NotFoundException("Shared chat not found or link was revoked"));

		List<MessageResponse> messages = chatMessageRepository
				.findByConversationIdOrderByCreatedAtAsc(conversation.getId())
				.stream()
				.map(this::toPublicMessage)
				.toList();

		return SharedConversationResponse.builder()
				.title(conversation.getTitle() == null || conversation.getTitle().isBlank()
						? "Shared chat"
						: conversation.getTitle())
				.sharedAt(conversation.getSharedAt())
				.messages(messages)
				.build();
	}

	private Conversation requireOwned(User user, String conversationId) {
		return conversationRepository.findByIdAndUserId(conversationId, user.getId())
				.orElseThrow(() -> new NotFoundException("Conversation not found"));
	}

	private ShareLinkResponse toShareLink(Conversation conversation) {
		boolean enabled = conversation.isShareEnabled()
				&& conversation.getShareToken() != null
				&& !conversation.getShareToken().isBlank();
		String token = enabled ? conversation.getShareToken() : null;
		return ShareLinkResponse.builder()
				.enabled(enabled)
				.shareToken(token)
				.sharePath(token == null ? null : "/share/" + token)
				.sharedAt(enabled ? conversation.getSharedAt() : null)
				.build();
	}

	private MessageResponse toPublicMessage(ChatMessage message) {
		List<AttachmentResponse> attachments = List.of();
		if (message.getAttachments() != null && !message.getAttachments().isEmpty()) {
			attachments = message.getAttachments().stream()
					.map(this::toPublicAttachment)
					.toList();
		}
		return MessageResponse.builder()
				.id(message.getId())
				.role(message.getRole())
				.content(message.getContent() == null ? "" : message.getContent())
				.attachments(attachments)
				.createdAt(message.getCreatedAt())
				.build();
	}

	/** Public view: metadata only — no auth-gated file URLs. */
	private AttachmentResponse toPublicAttachment(MessageAttachment attachment) {
		return AttachmentResponse.builder()
				.id(attachment.getId())
				.originalName(attachment.getOriginalName())
				.contentType(attachment.getContentType())
				.sizeBytes(attachment.getSizeBytes())
				.kind(attachment.getKind())
				.url(null)
				.build();
	}

	private static String newToken() {
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}
}
