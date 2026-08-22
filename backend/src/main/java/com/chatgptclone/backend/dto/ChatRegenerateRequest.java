package com.chatgptclone.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class ChatRegenerateRequest {

	@NotBlank
	private String conversationId;

	@NotBlank
	private String customModelId;

	@NotBlank
	@Size(max = 200)
	private String model;

	/** Optional — defaults to the latest assistant message in the conversation. */
	private String assistantMessageId;
}
