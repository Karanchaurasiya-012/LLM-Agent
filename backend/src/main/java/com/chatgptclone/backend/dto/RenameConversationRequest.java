package com.chatgptclone.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class RenameConversationRequest {

	@NotBlank
	@Size(max = 200)
	private String title;
}
