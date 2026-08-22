package com.chatgptclone.backend.model;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "users")
public class User implements UserDetails {

	public static final String ROLE_ADMIN = "ADMIN";
	public static final String ROLE_USER = "USER";

	@Id
	private String id;

	@Indexed(unique = true)
	private String email;

	private String passwordHash;

	private String fullName;

	/**
	 * ADMIN | USER
	 */
	@Builder.Default
	private String role = ROLE_USER;

	/**
	 * For USER accounts: the ADMIN who created/owns this user.
	 * Null for ADMIN accounts (each admin is their own workspace).
	 */
	@Indexed
	private String ownerAdminId;

	@Builder.Default
	private UiPermissions uiPermissions = UiPermissions.allEnabled();

	/**
	 * Custom model (provider) IDs this user may use. Assigned by an admin from the admin's models.
	 * Admins ignore this and use their own models.
	 */
	@Builder.Default
	private List<String> allowedCustomModelIds = List.of();

	@Builder.Default
	private boolean enabled = true;

	@CreatedDate
	private Instant createdAt;

	@LastModifiedDate
	private Instant updatedAt;

	public boolean isAdmin() {
		return ROLE_ADMIN.equalsIgnoreCase(role == null ? "" : role);
	}

	public UiPermissions effectivePermissions() {
		if (isAdmin()) {
			return UiPermissions.allEnabled();
		}
		return uiPermissions == null ? UiPermissions.allEnabled() : uiPermissions;
	}

	public List<String> effectiveAllowedCustomModelIds() {
		if (allowedCustomModelIds == null) {
			return List.of();
		}
		return allowedCustomModelIds.stream()
				.filter(id -> id != null && !id.isBlank())
				.distinct()
				.toList();
	}

	public boolean canUseCustomModel(String customModelId) {
		if (customModelId == null || customModelId.isBlank()) {
			return false;
		}
		return effectiveAllowedCustomModelIds().contains(customModelId);
	}

	@Override
	public Collection<? extends GrantedAuthority> getAuthorities() {
		String authority = isAdmin() ? "ROLE_ADMIN" : "ROLE_USER";
		return List.of(new SimpleGrantedAuthority(authority));
	}

	@Override
	public String getPassword() {
		return passwordHash;
	}

	@Override
	public String getUsername() {
		return email;
	}

	@Override
	public boolean isAccountNonExpired() {
		return true;
	}

	@Override
	public boolean isAccountNonLocked() {
		return true;
	}

	@Override
	public boolean isCredentialsNonExpired() {
		return true;
	}

	@Override
	public boolean isEnabled() {
		return enabled;
	}
}
