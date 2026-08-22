package com.chatgptclone.backend.dto;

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
public class ImageGenerateRequest {

	private String conversationId;

	private String projectId;

	@NotBlank(message = "Custom model is required")
	private String customModelId;

	@NotBlank(message = "Model is required")
	@Size(max = 200, message = "Model id is too long")
	private String model;

	@NotBlank(message = "Prompt is required")
	@Size(min = 1, max = 4000, message = "Prompt must be 1–4000 characters")
	private String prompt;

	/**
	 * Optional OpenAI-style size, e.g. 1024x1024. Ignored by Gemini native path.
	 */
	@Size(max = 32, message = "Invalid size")
	private String size;
}
