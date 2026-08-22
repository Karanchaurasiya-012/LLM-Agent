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
public class MemoryEntryRequest {

	@NotBlank(message = "Memory content is required")
	@Size(min = 1, max = 500, message = "Memory must be 1–500 characters")
	private String content;
}
