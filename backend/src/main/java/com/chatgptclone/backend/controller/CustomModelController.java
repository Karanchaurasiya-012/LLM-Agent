package com.chatgptclone.backend.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.chatgptclone.backend.dto.CustomModelRequest;
import com.chatgptclone.backend.dto.CustomModelResponse;
import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.service.CustomModelService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/models")
@RequiredArgsConstructor
public class CustomModelController {

	private final CustomModelService customModelService;

	@GetMapping
	public ResponseEntity<List<CustomModelResponse>> list(@AuthenticationPrincipal User user) {
		return ResponseEntity.ok(customModelService.list(user));
	}

	@PostMapping
	public ResponseEntity<CustomModelResponse> create(
			@AuthenticationPrincipal User user,
			@Valid @RequestBody CustomModelRequest request
	) {
		return ResponseEntity.status(HttpStatus.CREATED).body(customModelService.create(user, request));
	}

	@PutMapping("/{id}")
	public ResponseEntity<CustomModelResponse> update(
			@AuthenticationPrincipal User user,
			@PathVariable String id,
			@Valid @RequestBody CustomModelRequest request
	) {
		return ResponseEntity.ok(customModelService.update(user, id, request));
	}

	@DeleteMapping("/{id}")
	public ResponseEntity<Void> delete(
			@AuthenticationPrincipal User user,
			@PathVariable String id
	) {
		customModelService.delete(user, id);
		return ResponseEntity.noContent().build();
	}
}
