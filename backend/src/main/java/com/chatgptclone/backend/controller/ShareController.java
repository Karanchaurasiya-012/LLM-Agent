package com.chatgptclone.backend.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.chatgptclone.backend.dto.ShareLinkResponse;
import com.chatgptclone.backend.dto.SharedConversationResponse;
import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.service.ShareService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ShareController {

	private final ShareService shareService;

	@GetMapping("/conversations/{id}/share")
	public ResponseEntity<ShareLinkResponse> shareStatus(
			@AuthenticationPrincipal User user,
			@PathVariable String id
	) {
		return ResponseEntity.ok(shareService.getShareStatus(user, id));
	}

	@PostMapping("/conversations/{id}/share")
	public ResponseEntity<ShareLinkResponse> enableShare(
			@AuthenticationPrincipal User user,
			@PathVariable String id,
			@RequestParam(defaultValue = "false") boolean rotate
	) {
		return ResponseEntity.ok(shareService.enableShare(user, id, rotate));
	}

	@DeleteMapping("/conversations/{id}/share")
	public ResponseEntity<ShareLinkResponse> revokeShare(
			@AuthenticationPrincipal User user,
			@PathVariable String id
	) {
		return ResponseEntity.ok(shareService.revokeShare(user, id));
	}

	@GetMapping("/share/{token}")
	public ResponseEntity<SharedConversationResponse> publicShared(
			@PathVariable String token
	) {
		return ResponseEntity.ok(shareService.getPublicSharedConversation(token));
	}
}
