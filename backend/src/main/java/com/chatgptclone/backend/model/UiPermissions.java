package com.chatgptclone.backend.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UiPermissions {

	@Builder.Default
	private boolean showSettings = true;

	@Builder.Default
	private boolean showDarkMode = true;

	@Builder.Default
	private boolean showLogout = true;

	public static UiPermissions allEnabled() {
		return UiPermissions.builder()
				.showSettings(true)
				.showDarkMode(true)
				.showLogout(true)
				.build();
	}
}
