package com.chatgptclone.backend.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "invite_links")
public class InviteLink {

	@Id
	private String id;

	@Indexed(unique = true)
	private String token;

	@Indexed
	private String ownerAdminId;

	@Builder.Default
	private UiPermissions uiPermissions = UiPermissions.allEnabled();

	@Builder.Default
	private List<String> allowedCustomModelIds = new ArrayList<>();

	@Builder.Default
	private boolean enabled = true;

	@Builder.Default
	private int useCount = 0;

	private Instant expiresAt;

	@CreatedDate
	private Instant createdAt;
}
