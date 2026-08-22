package com.chatgptclone.backend.controller;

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

import com.chatgptclone.backend.dto.MemoryEnabledRequest;
import com.chatgptclone.backend.dto.MemoryEntryRequest;
import com.chatgptclone.backend.dto.MemoryProfileResponse;
import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.service.MemoryService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/memory")
@RequiredArgsConstructor
public class MemoryController {

	private final MemoryService memoryService;

	@GetMapping
	public ResponseEntity<MemoryProfileResponse> get(@AuthenticationPrincipal User user) {
		return ResponseEntity.ok(memoryService.getProfile(user));
	}

	@PutMapping("/enabled")
	public ResponseEntity<MemoryProfileResponse> setEnabled(
			@AuthenticationPrincipal User user,
			@Valid @RequestBody MemoryEnabledRequest request
	) {
		return ResponseEntity.ok(memoryService.setEnabled(user, Boolean.TRUE.equals(request.getEnabled())));
	}

	@PostMapping("/entries")
	public ResponseEntity<MemoryProfileResponse> addEntry(
			@AuthenticationPrincipal User user,
			@Valid @RequestBody MemoryEntryRequest request
	) {
		return ResponseEntity.status(HttpStatus.CREATED).body(memoryService.addEntry(user, request));
	}

	@PutMapping("/entries/{id}")
	public ResponseEntity<MemoryProfileResponse> updateEntry(
			@AuthenticationPrincipal User user,
			@PathVariable String id,
			@Valid @RequestBody MemoryEntryRequest request
	) {
		return ResponseEntity.ok(memoryService.updateEntry(user, id, request));
	}

	@DeleteMapping("/entries/{id}")
	public ResponseEntity<MemoryProfileResponse> deleteEntry(
			@AuthenticationPrincipal User user,
			@PathVariable String id
	) {
		return ResponseEntity.ok(memoryService.deleteEntry(user, id));
	}

	@DeleteMapping("/entries")
	public ResponseEntity<MemoryProfileResponse> clearAll(@AuthenticationPrincipal User user) {
		return ResponseEntity.ok(memoryService.clearAll(user));
	}
}
