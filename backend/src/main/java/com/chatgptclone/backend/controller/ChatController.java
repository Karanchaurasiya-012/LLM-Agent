package com.chatgptclone.backend.controller;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import com.chatgptclone.backend.dto.ChatEditResendRequest;
import com.chatgptclone.backend.dto.ChatRegenerateRequest;
import com.chatgptclone.backend.dto.ChatStreamRequest;
import com.chatgptclone.backend.dto.ConversationResponse;
import com.chatgptclone.backend.dto.ProviderModelResponse;
import com.chatgptclone.backend.dto.RenameConversationRequest;
import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.service.ChatService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ChatController {

	private final ChatService chatService;

	@GetMapping("/conversations")
	public ResponseEntity<List<ConversationResponse>> listConversations(@AuthenticationPrincipal User user) {
		return ResponseEntity.ok(chatService.listConversations(user));
	}

	@PostMapping("/conversations")
	public ResponseEntity<ConversationResponse> createConversation(
			@AuthenticationPrincipal User user,
			@RequestBody(required = false) Map<String, String> body
	) {
		String customModelId = body == null ? null : body.get("customModelId");
		String modelName = body == null ? null : body.get("model");
		String title = body == null ? null : body.get("title");
		String projectId = body == null ? null : body.get("projectId");
		if (customModelId == null || customModelId.isBlank()) {
			return ResponseEntity.badRequest().build();
		}
		return ResponseEntity.ok(chatService.createConversation(user, customModelId, modelName, title, projectId));
	}

	@GetMapping("/conversations/{id}")
	public ResponseEntity<ConversationResponse> getConversation(
			@AuthenticationPrincipal User user,
			@PathVariable String id
	) {
		return ResponseEntity.ok(chatService.getConversation(user, id));
	}

	@PatchMapping("/conversations/{id}")
	public ResponseEntity<ConversationResponse> renameConversation(
			@AuthenticationPrincipal User user,
			@PathVariable String id,
			@Valid @RequestBody RenameConversationRequest request
	) {
		return ResponseEntity.ok(chatService.renameConversation(user, id, request.getTitle()));
	}

	@DeleteMapping("/conversations/{id}")
	public ResponseEntity<Void> deleteConversation(
			@AuthenticationPrincipal User user,
			@PathVariable String id
	) {
		chatService.deleteConversation(user, id);
		return ResponseEntity.noContent().build();
	}

	@GetMapping("/models/{id}/provider-models")
	public ResponseEntity<List<ProviderModelResponse>> providerModels(
			@AuthenticationPrincipal User user,
			@PathVariable String id
	) {
		return ResponseEntity.ok(chatService.listProviderModels(user, id));
	}

	@PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	public ResponseEntity<StreamingResponseBody> streamChat(
			@AuthenticationPrincipal User user,
			@Valid @RequestBody ChatStreamRequest request
	) {
		StreamingResponseBody body = chatService.streamChat(user, request);
		return ResponseEntity.ok()
				.header(HttpHeaders.CACHE_CONTROL, "no-cache")
				.header("X-Accel-Buffering", "no")
				.contentType(MediaType.TEXT_EVENT_STREAM)
				.body(body);
	}

	@PostMapping(value = "/chat/regenerate", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	public ResponseEntity<StreamingResponseBody> regenerate(
			@AuthenticationPrincipal User user,
			@Valid @RequestBody ChatRegenerateRequest request
	) {
		StreamingResponseBody body = chatService.regenerate(user, request);
		return ResponseEntity.ok()
				.header(HttpHeaders.CACHE_CONTROL, "no-cache")
				.header("X-Accel-Buffering", "no")
				.contentType(MediaType.TEXT_EVENT_STREAM)
				.body(body);
	}

	@PostMapping(value = "/chat/edit-resend", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	public ResponseEntity<StreamingResponseBody> editResend(
			@AuthenticationPrincipal User user,
			@Valid @RequestBody ChatEditResendRequest request
	) {
		StreamingResponseBody body = chatService.editResend(user, request);
		return ResponseEntity.ok()
				.header(HttpHeaders.CACHE_CONTROL, "no-cache")
				.header("X-Accel-Buffering", "no")
				.contentType(MediaType.TEXT_EVENT_STREAM)
				.body(body);
	}

	@GetMapping(value = "/conversations/{id}/export", produces = "text/markdown;charset=UTF-8")
	public ResponseEntity<String> exportMarkdown(
			@AuthenticationPrincipal User user,
			@PathVariable String id
	) {
		String markdown = chatService.exportMarkdown(user, id);
		String filename = "chat-" + id + ".md";
		return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
				.contentType(new MediaType("text", "markdown", java.nio.charset.StandardCharsets.UTF_8))
				.body(markdown);
	}
}
