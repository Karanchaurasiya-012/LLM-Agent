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
public class SignupRequest {

	@NotBlank(message = "Full name is required")
	@Size(min = 2, max = 80, message = "Full name must be between 2 and 80 characters")
	@Pattern(
			regexp = "^[\\p{L}][\\p{L}\\s'.-]{1,79}$",
			message = "Full name may only contain letters, spaces, apostrophes, dots, and hyphens"
	)
	private String fullName;

	@NotBlank(message = "Email is required")
	@Email(message = "Enter a valid email address")
	@Size(max = 254, message = "Email must not exceed 254 characters")
	@Pattern(
			regexp = "^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$",
			message = "Enter a valid email address"
	)
	private String email;

	@NotBlank(message = "Password is required")
	@Size(min = 8, max = 72, message = "Password must be between 8 and 72 characters")
	@Pattern(
			regexp = "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d)(?=.*[!@#$%^&*()_+\\-=\\[\\]{};':\"\\\\|,.<>/?]).{8,72}$",
			message = "Password must include uppercase, lowercase, number, and special character"
	)
	private String password;

	@NotBlank(message = "Please confirm your password")
	private String confirmPassword;
}
