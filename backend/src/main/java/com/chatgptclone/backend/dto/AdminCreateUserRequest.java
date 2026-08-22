package com.chatgptclone.backend.dto;

import java.util.ArrayList;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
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
public class AdminCreateUserRequest {

	@NotBlank(message = "Full name is required")
	@Size(min = 2, max = 80, message = "Full name must be 2–80 characters")
	@Pattern(
			regexp = "^[\\p{L}][\\p{L}\\s.'-]{1,79}$",
			message = "Full name may only contain letters, spaces, and . ' -"
	)
	private String fullName;

	@NotBlank(message = "Email is required")
	@Email(message = "Enter a valid email address")
	@Size(max = 254, message = "Email must not exceed 254 characters")
	private String email;

	@NotBlank(message = "Password is required")
	@Size(min = 8, max = 72, message = "Password must be 8–72 characters")
	private String password;

	@Valid
	@Builder.Default
	private UiPermissionsDto uiPermissions = UiPermissionsDto.builder().build();

	@Builder.Default
	private List<String> allowedCustomModelIds = new ArrayList<>();
}
