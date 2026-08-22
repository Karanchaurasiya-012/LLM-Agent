package com.chatgptclone.backend.controller;

import java.util.List;

import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.chatgptclone.backend.dto.FileResponse;
import com.chatgptclone.backend.model.UploadedFile;
import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.service.FileStorageService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/files")
@RequiredArgsConstructor
public class FileController {

	private final FileStorageService fileStorageService;

	@PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	public ResponseEntity<List<FileResponse>> upload(
			@AuthenticationPrincipal User user,
			@RequestPart("files") MultipartFile[] files
	) {
		return ResponseEntity.ok(fileStorageService.storeAll(user, files));
	}

	@GetMapping("/{id}")
	public ResponseEntity<Resource> download(
			@AuthenticationPrincipal User user,
			@PathVariable String id
	) {
		UploadedFile meta = fileStorageService.requireOwned(user, id);
		Resource resource = fileStorageService.loadAsResource(user, id);
		MediaType mediaType;
		try {
			mediaType = MediaType.parseMediaType(meta.getContentType());
		} catch (Exception ex) {
			mediaType = MediaType.APPLICATION_OCTET_STREAM;
		}

		return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + meta.getOriginalName().replace("\"", "") + "\"")
				.contentType(mediaType)
				.body(resource);
	}
}
