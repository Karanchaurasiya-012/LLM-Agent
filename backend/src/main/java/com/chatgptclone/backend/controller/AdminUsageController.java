package com.chatgptclone.backend.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.chatgptclone.backend.dto.UsageSummaryResponse;
import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.service.UsageService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/admin/usage")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminUsageController {

	private final UsageService usageService;

	@GetMapping
	public ResponseEntity<UsageSummaryResponse> workspace(@AuthenticationPrincipal User admin) {
		return ResponseEntity.ok(usageService.workspaceUsage(admin));
	}
}
