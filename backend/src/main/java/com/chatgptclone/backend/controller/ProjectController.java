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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.chatgptclone.backend.dto.FileResponse;
import com.chatgptclone.backend.dto.ProjectRequest;
import com.chatgptclone.backend.dto.ProjectResponse;
import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.service.ProjectService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/projects")
@RequiredArgsConstructor
public class ProjectController {

	private final ProjectService projectService;

	@GetMapping
	public ResponseEntity<List<ProjectResponse>> list(@AuthenticationPrincipal User user) {
		return ResponseEntity.ok(projectService.list(user));
	}

	@PostMapping
	public ResponseEntity<ProjectResponse> create(
			@AuthenticationPrincipal User user,
			@Valid @RequestBody ProjectRequest request
	) {
		return ResponseEntity.status(HttpStatus.CREATED).body(projectService.create(user, request));
	}

	@GetMapping("/{id}")
	public ResponseEntity<ProjectResponse> get(
			@AuthenticationPrincipal User user,
			@PathVariable String id
	) {
		return ResponseEntity.ok(projectService.get(user, id));
	}

	@PutMapping("/{id}")
	public ResponseEntity<ProjectResponse> update(
			@AuthenticationPrincipal User user,
			@PathVariable String id,
			@Valid @RequestBody ProjectRequest request
	) {
		return ResponseEntity.ok(projectService.update(user, id, request));
	}

	@DeleteMapping("/{id}")
	public ResponseEntity<Void> delete(
			@AuthenticationPrincipal User user,
			@PathVariable String id
	) {
		projectService.delete(user, id);
		return ResponseEntity.noContent().build();
	}

	@GetMapping("/{id}/files")
	public ResponseEntity<List<FileResponse>> listFiles(
			@AuthenticationPrincipal User user,
			@PathVariable String id
	) {
		return ResponseEntity.ok(projectService.listFiles(user, id));
	}

	@PostMapping(value = "/{id}/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	public ResponseEntity<List<FileResponse>> uploadFiles(
			@AuthenticationPrincipal User user,
			@PathVariable String id,
			@RequestPart("files") MultipartFile[] files
	) {
		return ResponseEntity.status(HttpStatus.CREATED).body(projectService.uploadFiles(user, id, files));
	}

	@DeleteMapping("/{id}/files/{fileId}")
	public ResponseEntity<Void> deleteFile(
			@AuthenticationPrincipal User user,
			@PathVariable String id,
			@PathVariable String fileId
	) {
		projectService.deleteFile(user, id, fileId);
		return ResponseEntity.noContent().build();
	}
}
