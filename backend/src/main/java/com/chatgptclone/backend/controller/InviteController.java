package com.chatgptclone.backend.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.chatgptclone.backend.dto.AuthResponse;
import com.chatgptclone.backend.dto.CreateInviteRequest;
import com.chatgptclone.backend.dto.InviteJoinRequest;
import com.chatgptclone.backend.dto.InviteLinkResponse;
import com.chatgptclone.backend.dto.InvitePreviewResponse;
import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.service.InviteService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
public class InviteController {

	private final InviteService inviteService;

	@GetMapping("/api/admin/invites")
	@PreAuthorize("hasRole('ADMIN')")
	public ResponseEntity<List<InviteLinkResponse>> list(@AuthenticationPrincipal User admin) {
		return ResponseEntity.ok(inviteService.listInvites(admin));
	}

	@PostMapping("/api/admin/invites")
	@PreAuthorize("hasRole('ADMIN')")
	public ResponseEntity<InviteLinkResponse> create(
			@AuthenticationPrincipal User admin,
			@RequestBody(required = false) CreateInviteRequest request
	) {
		CreateInviteRequest body = request == null ? new CreateInviteRequest() : request;
		return ResponseEntity.status(HttpStatus.CREATED).body(inviteService.createInvite(admin, body));
	}

	@DeleteMapping("/api/admin/invites/{id}")
	@PreAuthorize("hasRole('ADMIN')")
	public ResponseEntity<InviteLinkResponse> revoke(
			@AuthenticationPrincipal User admin,
			@PathVariable String id
	) {
		return ResponseEntity.ok(inviteService.revokeInvite(admin, id));
	}

	@GetMapping("/api/invites/{token}")
	public ResponseEntity<InvitePreviewResponse> preview(@PathVariable String token) {
		return ResponseEntity.ok(inviteService.preview(token));
	}

	@PostMapping("/api/invites/{token}/join")
	public ResponseEntity<AuthResponse> join(
			@PathVariable String token,
			@Valid @RequestBody InviteJoinRequest request
	) {
		return ResponseEntity.status(HttpStatus.CREATED).body(inviteService.join(token, request));
	}
}
