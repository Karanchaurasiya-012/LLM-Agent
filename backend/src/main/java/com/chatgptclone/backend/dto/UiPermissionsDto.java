package com.chatgptclone.backend.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UiPermissionsDto {

	@Builder.Default
	private boolean showSettings = true;

	@Builder.Default
	private boolean showDarkMode = true;

	@Builder.Default
	private boolean showLogout = true;
}
