package com.chatgptclone.backend.dto;

import java.time.Instant;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserResponse {

	private String id;
	private String email;
	private String fullName;
	private String role;
	/** Present for USER accounts — the admin workspace they belong to. */
	private String ownerAdminId;
	private UiPermissionsDto uiPermissions;
	private List<String> allowedCustomModelIds;
	private Instant createdAt;
}
