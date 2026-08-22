package com.chatgptclone.backend.dto;

import java.time.Instant;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MessageResponse {

	private String id;
	private String role;
	private String content;
	private List<AttachmentResponse> attachments;
	private Instant createdAt;
}
