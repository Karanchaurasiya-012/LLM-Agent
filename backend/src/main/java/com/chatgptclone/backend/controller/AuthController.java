package com.chatgptclone.backend.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.chatgptclone.backend.dto.AuthConfigResponse;
import com.chatgptclone.backend.dto.AuthResponse;
import com.chatgptclone.backend.dto.LoginRequest;
import com.chatgptclone.backend.dto.SignupRequest;
import com.chatgptclone.backend.dto.UserResponse;
import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.service.AuthService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

	private final AuthService authService;

	@GetMapping("/config")
	public ResponseEntity<AuthConfigResponse> config() {
		return ResponseEntity.ok(authService.authConfig());
	}

	@PostMapping("/signup")
	public ResponseEntity<AuthResponse> signup(@Valid @RequestBody SignupRequest request) {
		AuthResponse response = authService.signup(request);
		return ResponseEntity.status(HttpStatus.CREATED).body(response);
	}

	@PostMapping("/login")
	public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
		return ResponseEntity.ok(authService.login(request));
	}

	@GetMapping("/me")
	public ResponseEntity<UserResponse> me(@AuthenticationPrincipal User user) {
		return ResponseEntity.ok(authService.me(user));
	}
}
