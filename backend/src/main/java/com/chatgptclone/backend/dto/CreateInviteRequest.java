package com.chatgptclone.backend.dto;

import java.util.ArrayList;
import java.util.List;

import jakarta.validation.Valid;
import lombok.Data;

@Data
public class CreateInviteRequest {

	@Valid
	private UiPermissionsDto uiPermissions;

	private List<String> allowedCustomModelIds = new ArrayList<>();
}
