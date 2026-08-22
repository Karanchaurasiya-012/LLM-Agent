package com.chatgptclone.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class ChatEditResendRequest {

	@NotBlank
	private String conversationId;

	@NotBlank
	private String customModelId;

	@NotBlank
	@Size(max = 200)
	private String model;

	@NotBlank
	private String userMessageId;

	@NotBlank(message = "Message is required")
	@Size(max = 16000, message = "Message must be at most 16000 characters")
	private String content;
}
