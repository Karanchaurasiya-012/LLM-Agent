package com.chatgptclone.backend.service;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;

import org.springframework.stereotype.Service;

import com.chatgptclone.backend.dto.AuthResponse;
import com.chatgptclone.backend.dto.CreateInviteRequest;
import com.chatgptclone.backend.dto.InviteJoinRequest;
import com.chatgptclone.backend.dto.InviteLinkResponse;
import com.chatgptclone.backend.dto.InvitePreviewResponse;
import com.chatgptclone.backend.dto.UiPermissionsDto;
import com.chatgptclone.backend.exception.BadRequestException;
import com.chatgptclone.backend.exception.ForbiddenException;
import com.chatgptclone.backend.exception.NotFoundException;
import com.chatgptclone.backend.model.CustomModel;
import com.chatgptclone.backend.model.InviteLink;
import com.chatgptclone.backend.model.UiPermissions;
import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.repository.CustomModelRepository;
import com.chatgptclone.backend.repository.InviteLinkRepository;
import com.chatgptclone.backend.repository.UserRepository;

@Service
public class InviteService {

	private static final SecureRandom RANDOM = new SecureRandom();

	private final InviteLinkRepository inviteLinkRepository;
	private final UserRepository userRepository;
	private final CustomModelRepository customModelRepository;
	private final AdminUserService adminUserService;
	private final AuthService authService;

	public InviteService(
			InviteLinkRepository inviteLinkRepository,
			UserRepository userRepository,
			CustomModelRepository customModelRepository,
			AdminUserService adminUserService,
			AuthService authService
	) {
		this.inviteLinkRepository = inviteLinkRepository;
		this.userRepository = userRepository;
		this.customModelRepository = customModelRepository;
		this.adminUserService = adminUserService;
		this.authService = authService;
	}

	public List<InviteLinkResponse> listInvites(User admin) {
		requireAdmin(admin);
		return inviteLinkRepository.findByOwnerAdminIdOrderByCreatedAtDesc(admin.getId()).stream()
				.map(this::toResponse)
				.toList();
	}

	public InviteLinkResponse createInvite(User admin, CreateInviteRequest request) {
		requireAdmin(admin);

		List<String> requested = request.getAllowedCustomModelIds();
		if (requested == null || requested.isEmpty()) {
			throw new BadRequestException("Select at least one model before creating an invite link");
		}

		List<String> adminOwned = customModelRepository.findByUserIdOrderByCreatedAtDesc(admin.getId()).stream()
				.map(CustomModel::getId)
				.toList();
		List<String> modelIds = requested.stream()
				.filter(id -> id != null && !id.isBlank())
				.map(String::trim)
				.distinct()
				.filter(adminOwned::contains)
				.toList();
		if (modelIds.isEmpty()) {
			throw new BadRequestException("Pick models from your Custom models only");
		}

		UiPermissionsDto perms = request.getUiPermissions();
		if (perms == null) {
			perms = UiPermissionsDto.builder()
					.showSettings(true)
					.showDarkMode(true)
					.showLogout(true)
					.build();
		}

		// Disable previous active invites so one clear join URL stays current.
		for (InviteLink existing : inviteLinkRepository.findByOwnerAdminIdOrderByCreatedAtDesc(admin.getId())) {
			if (existing.isEnabled()) {
				existing.setEnabled(false);
				inviteLinkRepository.save(existing);
			}
		}

		InviteLink link = InviteLink.builder()
				.token(newToken())
				.ownerAdminId(admin.getId())
				.uiPermissions(UiPermissions.builder()
						.showSettings(perms.isShowSettings())
						.showDarkMode(perms.isShowDarkMode())
						.showLogout(perms.isShowLogout())
						.build())
				.allowedCustomModelIds(modelIds)
				.enabled(true)
				.useCount(0)
				.build();

		return toResponse(inviteLinkRepository.save(link));
	}

	public InviteLinkResponse revokeInvite(User admin, String id) {
		requireAdmin(admin);
		InviteLink link = inviteLinkRepository.findById(id)
				.filter(item -> admin.getId().equals(item.getOwnerAdminId()))
				.orElseThrow(() -> new NotFoundException("Invite link not found"));
		link.setEnabled(false);
		return toResponse(inviteLinkRepository.save(link));
	}

	public InvitePreviewResponse preview(String token) {
		InviteLink link = inviteLinkRepository.findByToken(token == null ? "" : token.trim())
				.orElse(null);
		if (link == null || !link.isEnabled()) {
			return InvitePreviewResponse.builder()
					.token(token)
					.valid(false)
					.message("This invite link is invalid or has been revoked")
					.build();
		}
		if (link.getExpiresAt() != null && link.getExpiresAt().isBefore(Instant.now())) {
			return InvitePreviewResponse.builder()
					.token(token)
					.valid(false)
					.message("This invite link has expired")
					.build();
		}

		User admin = userRepository.findById(link.getOwnerAdminId()).orElse(null);
		String adminName = admin == null || admin.getFullName() == null || admin.getFullName().isBlank()
				? "your admin"
				: admin.getFullName();

		return InvitePreviewResponse.builder()
				.token(link.getToken())
				.adminName(adminName)
				.valid(true)
				.message("Create your user account to join this workspace")
				.build();
	}

	public AuthResponse join(String token, InviteJoinRequest request) {
		InviteLink link = inviteLinkRepository.findByToken(token == null ? "" : token.trim())
				.orElseThrow(() -> new NotFoundException("Invite link not found"));

		if (!link.isEnabled()) {
			throw new ForbiddenException("This invite link has been revoked");
		}
		if (link.getExpiresAt() != null && link.getExpiresAt().isBefore(Instant.now())) {
			throw new ForbiddenException("This invite link has expired");
		}

		if (!request.getPassword().equals(request.getConfirmPassword())) {
			throw new BadRequestException("Password and confirm password do not match");
		}

		User admin = userRepository.findById(link.getOwnerAdminId())
				.orElseThrow(() -> new BadRequestException("Invite owner no longer exists"));
		if (!admin.isAdmin() || !admin.isEnabled()) {
			throw new ForbiddenException("Invite owner is not available");
		}

		UiPermissions perms = link.getUiPermissions() == null
				? UiPermissions.allEnabled()
				: link.getUiPermissions();

		// Prefer models stored on the invite; if missing, grant all current admin providers.
		List<String> modelIds = link.getAllowedCustomModelIds();
		if (modelIds == null || modelIds.isEmpty()) {
			modelIds = customModelRepository.findByUserIdOrderByCreatedAtDesc(admin.getId()).stream()
					.map(CustomModel::getId)
					.toList();
		}

		User created = adminUserService.createManagedUser(
				admin,
				request.getFullName(),
				request.getEmail(),
				request.getPassword(),
				UiPermissionsDto.builder()
						.showSettings(perms.isShowSettings())
						.showDarkMode(perms.isShowDarkMode())
						.showLogout(perms.isShowLogout())
						.build(),
				modelIds
		);

		link.setUseCount(link.getUseCount() + 1);
		inviteLinkRepository.save(link);

		return authService.buildAuthResponse(created);
	}

	private InviteLinkResponse toResponse(InviteLink link) {
		UiPermissions perms = link.getUiPermissions() == null
				? UiPermissions.allEnabled()
				: link.getUiPermissions();
		return InviteLinkResponse.builder()
				.id(link.getId())
				.token(link.getToken())
				.joinPath("/join/" + link.getToken())
				.enabled(link.isEnabled())
				.useCount(link.getUseCount())
				.allowedCustomModelIds(link.getAllowedCustomModelIds() == null
						? List.of()
						: link.getAllowedCustomModelIds())
				.uiPermissions(UiPermissionsDto.builder()
						.showSettings(perms.isShowSettings())
						.showDarkMode(perms.isShowDarkMode())
						.showLogout(perms.isShowLogout())
						.build())
				.createdAt(link.getCreatedAt())
				.expiresAt(link.getExpiresAt())
				.build();
	}

	private void requireAdmin(User admin) {
		if (admin == null || !admin.isAdmin()) {
			throw new ForbiddenException("Only admins can manage invite links");
		}
	}

	private static String newToken() {
		byte[] bytes = new byte[24];
		RANDOM.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}
}
