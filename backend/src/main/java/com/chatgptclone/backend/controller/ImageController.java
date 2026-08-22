package com.chatgptclone.backend.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.chatgptclone.backend.dto.ImageGenerateRequest;
import com.chatgptclone.backend.dto.ImageGenerateResponse;
import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.service.ImageGenerationService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/images")
@RequiredArgsConstructor
public class ImageController {

	private final ImageGenerationService imageGenerationService;

	@PostMapping("/generate")
	public ResponseEntity<ImageGenerateResponse> generate(
			@AuthenticationPrincipal User user,
			@Valid @RequestBody ImageGenerateRequest request
	) {
		return ResponseEntity.ok(imageGenerationService.generate(user, request));
	}
}
