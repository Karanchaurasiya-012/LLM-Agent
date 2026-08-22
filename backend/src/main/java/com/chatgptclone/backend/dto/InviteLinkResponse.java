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
public class InviteLinkResponse {
	private String id;
	private String token;
	private String joinPath;
	private boolean enabled;
	private int useCount;
	private List<String> allowedCustomModelIds;
	private UiPermissionsDto uiPermissions;
	private Instant createdAt;
	private Instant expiresAt;
}
