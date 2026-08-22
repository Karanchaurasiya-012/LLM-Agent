package com.chatgptclone.backend.config;

import java.util.Comparator;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import com.chatgptclone.backend.model.UiPermissions;
import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.repository.UserRepository;

/**
 * Migrates legacy users, optionally creates bootstrap ADMIN, and attaches
 * orphan USER accounts (no ownerAdminId) to a single existing admin when safe.
 */
@Component
public class AdminBootstrap implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

	private final UserRepository userRepository;
	private final AuthProperties authProperties;
	private final PasswordEncoder passwordEncoder;

	public AdminBootstrap(
			UserRepository userRepository,
			AuthProperties authProperties,
			PasswordEncoder passwordEncoder
	) {
		this.userRepository = userRepository;
		this.authProperties = authProperties;
		this.passwordEncoder = passwordEncoder;
	}

	@Override
	public void run(ApplicationArguments args) {
		boolean hasAdmin = userRepository.existsByRoleIgnoreCase(User.ROLE_ADMIN);
		for (User user : userRepository.findAll()) {
			boolean dirty = false;
			if (user.getRole() == null || user.getRole().isBlank()) {
				user.setRole(hasAdmin ? User.ROLE_USER : User.ROLE_ADMIN);
				hasAdmin = true;
				dirty = true;
			}
			if (user.getUiPermissions() == null) {
				user.setUiPermissions(UiPermissions.allEnabled());
				dirty = true;
			}
			if (user.isAdmin() && user.getOwnerAdminId() != null) {
				user.setOwnerAdminId(null);
				dirty = true;
			}
			if (dirty) {
				userRepository.save(user);
				log.info("Migrated user {} → role {}", user.getEmail(), user.getRole());
			}
		}

		if (!userRepository.existsByRoleIgnoreCase(User.ROLE_ADMIN)) {
			createBootstrapAdminIfConfigured();
		}

		attachOrphanUsersIfSingleAdmin();

		if (!userRepository.existsByRoleIgnoreCase(User.ROLE_ADMIN)) {
			log.warn(
					"No ADMIN account found. Either enable signup (self-signup creates ADMIN) "
							+ "or set app.auth.bootstrap-admin-email / password and restart."
			);
		}
	}

	private void attachOrphanUsersIfSingleAdmin() {
		List<User> admins = userRepository.findAll().stream()
				.filter(User::isAdmin)
				.sorted(Comparator.comparing(
						User::getCreatedAt,
						Comparator.nullsLast(Comparator.naturalOrder())
				))
				.toList();
		if (admins.size() != 1) {
			long orphans = userRepository.findByRoleIgnoreCaseAndOwnerAdminIdIsNull(User.ROLE_USER).size();
			if (orphans > 0 && admins.size() > 1) {
				log.warn(
						"{} USER account(s) have no ownerAdminId and multiple admins exist — "
								+ "they will not appear in any admin Users panel until linked manually.",
						orphans
				);
			}
			return;
		}

		String adminId = admins.get(0).getId();
		List<User> orphans = userRepository.findByRoleIgnoreCaseAndOwnerAdminIdIsNull(User.ROLE_USER);
		for (User orphan : orphans) {
			orphan.setOwnerAdminId(adminId);
			userRepository.save(orphan);
			log.info("Linked orphan USER {} → admin {}", orphan.getEmail(), admins.get(0).getEmail());
		}
	}

	private void createBootstrapAdminIfConfigured() {
		String email = authProperties.getBootstrapAdminEmail() == null
				? ""
				: authProperties.getBootstrapAdminEmail().trim().toLowerCase();
		String password = authProperties.getBootstrapAdminPassword() == null
				? ""
				: authProperties.getBootstrapAdminPassword();
		String name = authProperties.getBootstrapAdminName() == null
				|| authProperties.getBootstrapAdminName().isBlank()
				? "Admin"
				: authProperties.getBootstrapAdminName().trim();

		if (!StringUtils.hasText(email) || !StringUtils.hasText(password)) {
			return;
		}
		if (password.length() < 8) {
			log.error("Bootstrap admin password must be at least 8 characters — skipped");
			return;
		}

		if (userRepository.existsByEmailIgnoreCase(email)) {
			User existing = userRepository.findByEmailIgnoreCase(email).orElse(null);
			if (existing != null && !existing.isAdmin()) {
				existing.setRole(User.ROLE_ADMIN);
				existing.setOwnerAdminId(null);
				userRepository.save(existing);
				log.info("Promoted existing user {} to ADMIN (bootstrap)", email);
			}
			return;
		}

		User admin = User.builder()
				.email(email)
				.fullName(name)
				.passwordHash(passwordEncoder.encode(password))
				.role(User.ROLE_ADMIN)
				.ownerAdminId(null)
				.uiPermissions(UiPermissions.allEnabled())
				.enabled(true)
				.build();
		userRepository.save(admin);
		log.info("Created bootstrap ADMIN account: {}", email);
	}
}
