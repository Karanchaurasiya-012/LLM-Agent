package com.chatgptclone.backend.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ImageGenerateResponse {

	private String conversationId;
	private String title;
	private String customModelId;
	private String model;
	private MessageResponse userMessage;
	private MessageResponse assistantMessage;
}
