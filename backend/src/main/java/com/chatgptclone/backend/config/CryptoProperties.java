package com.chatgptclone.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.crypto")
public class CryptoProperties {

	/**
	 * AES key material (any string; hashed to 256-bit). Falls back to JWT secret if blank.
	 */
	private String secret = "";

	public String getSecret() {
		return secret;
	}

	public void setSecret(String secret) {
		this.secret = secret;
	}
}
