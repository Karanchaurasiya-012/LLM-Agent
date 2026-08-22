package com.chatgptclone.backend.service;

import java.util.List;
import java.util.Locale;

import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import com.chatgptclone.backend.config.AuthProperties;
import com.chatgptclone.backend.dto.AuthConfigResponse;
import com.chatgptclone.backend.dto.AuthResponse;
import com.chatgptclone.backend.dto.LoginRequest;
import com.chatgptclone.backend.dto.SignupRequest;
import com.chatgptclone.backend.dto.UiPermissionsDto;
import com.chatgptclone.backend.dto.UserResponse;
import com.chatgptclone.backend.exception.BadRequestException;
import com.chatgptclone.backend.exception.ConflictException;
import com.chatgptclone.backend.exception.ForbiddenException;
import com.chatgptclone.backend.model.UiPermissions;
import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.repository.UserRepository;
import com.chatgptclone.backend.security.JwtService;

@Service
public class AuthService {

	private final UserRepository userRepository;
	private final PasswordEncoder passwordEncoder;
	private final JwtService jwtService;
	private final AuthenticationManager authenticationManager;
	private final AuthProperties authProperties;

	public AuthService(
			UserRepository userRepository,
			PasswordEncoder passwordEncoder,
			JwtService jwtService,
			AuthenticationManager authenticationManager,
			AuthProperties authProperties
	) {
		this.userRepository = userRepository;
		this.passwordEncoder = passwordEncoder;
		this.jwtService = jwtService;
		this.authenticationManager = authenticationManager;
		this.authProperties = authProperties;
	}

	public AuthConfigResponse authConfig() {
		return AuthConfigResponse.builder()
				.signupEnabled(authProperties.isSignupEnabled())
				.build();
	}

	public AuthResponse signup(SignupRequest request) {
		if (!authProperties.isSignupEnabled()) {
			throw new ForbiddenException(
					"Signup is disabled. Ask an admin to create your account."
			);
		}

		String email = normalizeEmail(request.getEmail());
		String fullName = request.getFullName().trim().replaceAll("\\s+", " ");
		String password = request.getPassword();
		String confirmPassword = request.getConfirmPassword();

		if (!password.equals(confirmPassword)) {
			throw new BadRequestException("Password and confirm password do not match");
		}

		if (userRepository.existsByEmailIgnoreCase(email)) {
			throw new ConflictException("An account with this email already exists");
		}

		// Self-signup creates a new ADMIN workspace (isolated from other admins).
		// Regular USER accounts are created only by an admin in Settings → Users.
		User user = User.builder()
				.email(email)
				.fullName(fullName)
				.passwordHash(passwordEncoder.encode(password))
				.role(User.ROLE_ADMIN)
				.ownerAdminId(null)
				.uiPermissions(UiPermissions.allEnabled())
				.enabled(true)
				.build();

		User saved = userRepository.save(user);
		return buildAuthResponse(saved);
	}

	public AuthResponse login(LoginRequest request) {
		String email = normalizeEmail(request.getEmail());
		String loginAs = request.getLoginAs() == null
				? User.ROLE_USER
				: request.getLoginAs().trim().toUpperCase(Locale.ROOT);

		authenticationManager.authenticate(
				new UsernamePasswordAuthenticationToken(email, request.getPassword())
		);

		User user = userRepository.findByEmailIgnoreCase(email)
				.orElseThrow(() -> new BadRequestException("Invalid email or password"));

		String role = user.getRole() == null || user.getRole().isBlank()
				? User.ROLE_USER
				: user.getRole().trim().toUpperCase(Locale.ROOT);

		if (!loginAs.equals(role)) {
			if (User.ROLE_ADMIN.equals(loginAs)) {
				throw new BadRequestException("This account is not an admin. Sign in as User.");
			}
			throw new BadRequestException("This account is an admin. Sign in as Admin.");
		}

		return buildAuthResponse(user);
	}

	public UserResponse me(User user) {
		return toUserResponse(user);
	}

	public AuthResponse buildAuthResponse(User user) {
		String token = jwtService.generateToken(user);
		return AuthResponse.builder()
				.accessToken(token)
				.tokenType("Bearer")
				.expiresInMs(jwtService.getExpirationMs())
				.user(toUserResponse(user))
				.build();
	}

	public UserResponse toUserResponse(User user) {
		UiPermissions permissions = user.effectivePermissions();
		return UserResponse.builder()
				.id(user.getId())
				.email(user.getEmail())
				.fullName(user.getFullName())
				.role(user.isAdmin() ? User.ROLE_ADMIN : User.ROLE_USER)
				.ownerAdminId(user.isAdmin() ? null : user.getOwnerAdminId())
				.uiPermissions(UiPermissionsDto.builder()
						.showSettings(permissions.isShowSettings())
						.showDarkMode(permissions.isShowDarkMode())
						.showLogout(permissions.isShowLogout())
						.build())
				.allowedCustomModelIds(
						user.isAdmin() ? List.of() : user.effectiveAllowedCustomModelIds()
				)
				.createdAt(user.getCreatedAt())
				.build();
	}

	private String normalizeEmail(String email) {
		return email.trim().toLowerCase(Locale.ROOT);
	}
}
