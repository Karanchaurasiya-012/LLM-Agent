package com.chatgptclone.backend.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.chatgptclone.backend.dto.FileResponse;
import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.service.ProjectService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/library")
@RequiredArgsConstructor
public class LibraryController {

	private final ProjectService projectService;

	@GetMapping("/files")
	public ResponseEntity<List<FileResponse>> listFiles(@AuthenticationPrincipal User user) {
		return ResponseEntity.ok(projectService.listLibraryFiles(user));
	}

	@PostMapping(value = "/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	public ResponseEntity<List<FileResponse>> uploadFiles(
			@AuthenticationPrincipal User user,
			@RequestPart("files") MultipartFile[] files
	) {
		return ResponseEntity.status(HttpStatus.CREATED).body(projectService.uploadLibraryFiles(user, files));
	}

	@DeleteMapping("/files/{fileId}")
	public ResponseEntity<Void> deleteFile(
			@AuthenticationPrincipal User user,
			@PathVariable String fileId
	) {
		projectService.deleteLibraryFile(user, fileId);
		return ResponseEntity.noContent().build();
	}
}
