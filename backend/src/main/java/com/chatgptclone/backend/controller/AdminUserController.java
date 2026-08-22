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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.chatgptclone.backend.dto.AdminCreateUserRequest;
import com.chatgptclone.backend.dto.AdminUpdateUserRequest;
import com.chatgptclone.backend.dto.UserResponse;
import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.service.AdminUserService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/admin/users")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminUserController {

	private final AdminUserService adminUserService;

	@GetMapping
	public ResponseEntity<List<UserResponse>> list(@AuthenticationPrincipal User admin) {
		return ResponseEntity.ok(adminUserService.listUsers(admin));
	}

	@PostMapping
	public ResponseEntity<UserResponse> create(
			@AuthenticationPrincipal User admin,
			@Valid @RequestBody AdminCreateUserRequest request
	) {
		return ResponseEntity.status(HttpStatus.CREATED).body(adminUserService.createUser(admin, request));
	}

	@PutMapping("/{id}")
	public ResponseEntity<UserResponse> update(
			@AuthenticationPrincipal User admin,
			@PathVariable String id,
			@Valid @RequestBody AdminUpdateUserRequest request
	) {
		return ResponseEntity.ok(adminUserService.updateUser(admin, id, request));
	}

	@DeleteMapping("/{id}")
	public ResponseEntity<Void> delete(
			@AuthenticationPrincipal User admin,
			@PathVariable String id
	) {
		adminUserService.deleteUser(id, admin);
		return ResponseEntity.noContent().build();
	}
}
