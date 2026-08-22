package com.chatgptclone.backend.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class InviteJoinRequest {

	@NotBlank(message = "Full name is required")
	@Size(min = 2, max = 80)
	@Pattern(
			regexp = "^[\\p{L}][\\p{L}\\s.'-]{1,79}$",
			message = "Full name may only contain letters, spaces, and . ' -"
	)
	private String fullName;

	@NotBlank
	@Email
	@Size(max = 254)
	private String email;

	@NotBlank
	@Size(min = 8, max = 72)
	private String password;

	@NotBlank
	@Size(min = 8, max = 72)
	private String confirmPassword;
}
