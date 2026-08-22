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
public class ProjectRequest {

	@NotBlank(message = "Project name is required")
	@Size(min = 1, max = 80, message = "Project name must be 1–80 characters")
	private String name;

	@Size(max = 500, message = "Description must be at most 500 characters")
	private String description;
}
