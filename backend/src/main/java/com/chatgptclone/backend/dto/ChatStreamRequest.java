package com.chatgptclone.backend.dto;

import java.util.ArrayList;
import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatStreamRequest {

	private String conversationId;

	private String projectId;

	@NotBlank(message = "Custom model is required")
	private String customModelId;

	@NotBlank(message = "Model name is required")
	@Size(max = 200, message = "Model name is too long")
	private String model;

	@Size(max = 16000, message = "Message must be at most 16000 characters")
	private String content;

	@Builder.Default
	@Size(max = 10, message = "Too many attachments")
	private List<String> attachmentIds = new ArrayList<>();
}
