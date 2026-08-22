package com.chatgptclone.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CustomModelRequest {

	@NotBlank(message = "Name is required")
	@Size(min = 1, max = 80, message = "Name must be between 1 and 80 characters")
	private String name;

	@NotBlank(message = "API base URL is required")
	@Size(max = 500, message = "API base URL must not exceed 500 characters")
	@Pattern(
			regexp = "^https?://.+",
			message = "API base URL must start with http:// or https://"
	)
	private String baseUrl;

	@Size(max = 500, message = "API key must not exceed 500 characters")
	private String apiKey;
}
