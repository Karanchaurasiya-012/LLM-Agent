package com.chatgptclone.backend.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AttachmentResponse {

	private String id;
	private String originalName;
	private String contentType;
	private long sizeBytes;
	private String kind;
	private String url;
}
