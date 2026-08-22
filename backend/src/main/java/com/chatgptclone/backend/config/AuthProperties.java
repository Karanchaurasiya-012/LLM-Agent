package com.chatgptclone.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.auth")
public class AuthProperties {

	/**
	 * When false, public signup is closed (invite-only via admin-created users).
	 */
	private boolean signupEnabled = false;

	/**
	 * Optional bootstrap admin created on startup when no ADMIN exists.
	 */
	private String bootstrapAdminEmail = "";
	private String bootstrapAdminPassword = "";
	private String bootstrapAdminName = "Admin";

	public boolean isSignupEnabled() {
		return signupEnabled;
	}

	public void setSignupEnabled(boolean signupEnabled) {
		this.signupEnabled = signupEnabled;
	}

	public String getBootstrapAdminEmail() {
		return bootstrapAdminEmail;
	}

	public void setBootstrapAdminEmail(String bootstrapAdminEmail) {
		this.bootstrapAdminEmail = bootstrapAdminEmail;
	}

	public String getBootstrapAdminPassword() {
		return bootstrapAdminPassword;
	}

	public void setBootstrapAdminPassword(String bootstrapAdminPassword) {
		this.bootstrapAdminPassword = bootstrapAdminPassword;
	}

	public String getBootstrapAdminName() {
		return bootstrapAdminName;
	}

	public void setBootstrapAdminName(String bootstrapAdminName) {
		this.bootstrapAdminName = bootstrapAdminName;
	}
}
