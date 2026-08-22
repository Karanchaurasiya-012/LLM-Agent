package com.chatgptclone.backend.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import com.chatgptclone.backend.dto.AdminCreateUserRequest;
import com.chatgptclone.backend.dto.AdminUpdateUserRequest;
import com.chatgptclone.backend.dto.UiPermissionsDto;
import com.chatgptclone.backend.dto.UserResponse;
import com.chatgptclone.backend.exception.BadRequestException;
import com.chatgptclone.backend.exception.ConflictException;
import com.chatgptclone.backend.exception.ForbiddenException;
import com.chatgptclone.backend.exception.NotFoundException;
import com.chatgptclone.backend.model.CustomModel;
import com.chatgptclone.backend.model.UiPermissions;
import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.repository.CustomModelRepository;
import com.chatgptclone.backend.repository.UserRepository;

@Service
public class AdminUserService {

	private final UserRepository userRepository;
	private final CustomModelRepository customModelRepository;
	private final PasswordEncoder passwordEncoder;
	private final AuthService authService;

	public AdminUserService(
			UserRepository userRepository,
			CustomModelRepository customModelRepository,
			PasswordEncoder passwordEncoder,
			AuthService authService
	) {
		this.userRepository = userRepository;
		this.customModelRepository = customModelRepository;
		this.passwordEncoder = passwordEncoder;
		this.authService = authService;
	}

	public List<UserResponse> listUsers(User admin) {
		requireAdmin(admin);
		return userRepository.findByOwnerAdminIdOrderByCreatedAtDesc(admin.getId()).stream()
				.map(authService::toUserResponse)
				.toList();
	}

	public UserResponse createUser(User admin, AdminCreateUserRequest request) {
		requireAdmin(admin);
		User saved = createManagedUser(
				admin,
				request.getFullName(),
				request.getEmail(),
				request.getPassword(),
				request.getUiPermissions(),
				request.getAllowedCustomModelIds()
		);
		return authService.toUserResponse(saved);
	}

	/**
	 * Shared create path for Settings → Users and invite-link join.
	 */
	public User createManagedUser(
			User admin,
			String fullNameRaw,
			String emailRaw,
			String password,
			UiPermissionsDto uiPermissions,
			List<String> allowedCustomModelIds
	) {
		requireAdmin(admin);

		String email = emailRaw.trim().toLowerCase(Locale.ROOT);
		String fullName = fullNameRaw.trim().replaceAll("\\s+", " ");

		if (userRepository.existsByEmailIgnoreCase(email)) {
			throw new ConflictException("An account with this email already exists");
		}

		List<String> allowedIds = resolveAllowedModelIds(admin, allowedCustomModelIds);

		User user = User.builder()
				.email(email)
				.fullName(fullName)
				.passwordHash(passwordEncoder.encode(password))
				.role(User.ROLE_USER)
				.ownerAdminId(admin.getId())
				.uiPermissions(fromDto(uiPermissions))
				.allowedCustomModelIds(allowedIds)
				.enabled(true)
				.build();

		return userRepository.save(user);
	}

	public UserResponse updateUser(User admin, String id, AdminUpdateUserRequest request) {
		requireAdmin(admin);
		User user = requireOwnedUser(admin, id);

		if (request.getFullName() != null && !request.getFullName().isBlank()) {
			user.setFullName(request.getFullName().trim().replaceAll("\\s+", " "));
		}
		if (request.getPassword() != null && !request.getPassword().isBlank()) {
			user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
		}
		if (request.getEnabled() != null) {
			user.setEnabled(request.getEnabled());
		}
		if (request.getUiPermissions() != null) {
			user.setUiPermissions(fromDto(request.getUiPermissions()));
		}
		if (request.getAllowedCustomModelIds() != null) {
			user.setAllowedCustomModelIds(resolveAllowedModelIds(admin, request.getAllowedCustomModelIds()));
		}
		// Keep ownership pinned to this admin workspace.
		user.setOwnerAdminId(admin.getId());
		user.setRole(User.ROLE_USER);

		return authService.toUserResponse(userRepository.save(user));
	}

	public void deleteUser(String id, User admin) {
		requireAdmin(admin);
		User user = requireOwnedUser(admin, id);

		if (user.getId().equals(admin.getId())) {
			throw new BadRequestException("You cannot delete your own account");
		}

		userRepository.delete(user);
	}

	/**
	 * Remove a deleted provider from allow-lists of users under this admin.
	 */
	public void pruneAllowedModelId(String ownerAdminId, String customModelId) {
		if (customModelId == null || customModelId.isBlank() || ownerAdminId == null || ownerAdminId.isBlank()) {
			return;
		}
		List<User> dirty = new ArrayList<>();
		for (User user : userRepository.findByOwnerAdminIdOrderByCreatedAtDesc(ownerAdminId)) {
			List<String> allowed = user.getAllowedCustomModelIds();
			if (allowed == null || !allowed.contains(customModelId)) {
				continue;
			}
			user.setAllowedCustomModelIds(
					allowed.stream().filter(id -> !customModelId.equals(id)).toList()
			);
			dirty.add(user);
		}
		if (!dirty.isEmpty()) {
			userRepository.saveAll(dirty);
		}
	}

	private User requireOwnedUser(User admin, String id) {
		User user = userRepository.findByIdAndOwnerAdminId(id, admin.getId())
				.orElseThrow(() -> new NotFoundException("User not found"));

		if (user.isAdmin()) {
			throw new BadRequestException("Admin accounts cannot be managed here");
		}
		return user;
	}

	private void requireAdmin(User admin) {
		if (admin == null || !admin.isAdmin()) {
			throw new ForbiddenException("Only admins can manage users");
		}
	}

	private List<String> resolveAllowedModelIds(User admin, List<String> requested) {
		if (requested == null || requested.isEmpty()) {
			return List.of();
		}

		List<String> cleaned = requested.stream()
				.filter(id -> id != null && !id.isBlank())
				.map(String::trim)
				.distinct()
				.toList();

		if (cleaned.isEmpty()) {
			return List.of();
		}

		Set<String> adminOwned = new HashSet<>();
		for (CustomModel model : customModelRepository.findByUserIdOrderByCreatedAtDesc(admin.getId())) {
			adminOwned.add(model.getId());
		}

		List<String> invalid = cleaned.stream().filter(id -> !adminOwned.contains(id)).toList();
		if (!invalid.isEmpty()) {
			throw new BadRequestException(
					"Pick models from your available providers only"
			);
		}

		return cleaned;
	}

	private UiPermissions fromDto(UiPermissionsDto dto) {
		if (dto == null) {
			return UiPermissions.allEnabled();
		}
		return UiPermissions.builder()
				.showSettings(dto.isShowSettings())
				.showDarkMode(dto.isShowDarkMode())
				.showLogout(dto.isShowLogout())
				.build();
	}
}
