package com.chatgptclone.backend.dto;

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
public class LoginRequest {

	@NotBlank(message = "Email is required")
	@Email(message = "Enter a valid email address")
	@Size(max = 254, message = "Email must not exceed 254 characters")
	private String email;

	@NotBlank(message = "Password is required")
	@Size(min = 1, max = 72, message = "Password must not exceed 72 characters")
	private String password;

	/**
	 * USER or ADMIN — must match the account role.
	 */
	@NotBlank(message = "Login type is required")
	@Pattern(regexp = "(?i)USER|ADMIN", message = "Login as User or Admin")
	private String loginAs;
}
