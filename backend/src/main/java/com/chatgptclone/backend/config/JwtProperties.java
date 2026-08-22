package com.chatgptclone.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

@Data
@ConfigurationProperties(prefix = "app.jwt")
public class JwtProperties {

	/**
	 * HMAC secret — must be at least 32 characters for HS256.
	 */
	private String secret;

	/**
	 * Token lifetime in milliseconds (default 24h via application.properties).
	 */
	private long expirationMs = 86_400_000L;
}
