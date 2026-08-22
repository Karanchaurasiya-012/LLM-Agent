package com.chatgptclone.backend.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdminUpdateUserRequest {

	@Size(min = 2, max = 80, message = "Full name must be 2–80 characters")
	private String fullName;

	@Size(min = 8, max = 72, message = "Password must be 8–72 characters")
	private String password;

	private Boolean enabled;

	@Valid
	private UiPermissionsDto uiPermissions;

	private List<String> allowedCustomModelIds;
}
