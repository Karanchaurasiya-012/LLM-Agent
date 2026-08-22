package com.chatgptclone.backend.config;

import java.util.Arrays;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

@Data
@ConfigurationProperties(prefix = "app.cors")
public class CorsProperties {

	/**
	 * Comma-separated allowed origins, e.g. http://localhost:3000
	 */
	private String allowedOrigins = "http://localhost:3000";

	public List<String> getAllowedOriginList() {
		return Arrays.stream(allowedOrigins.split(","))
				.map(String::trim)
				.filter(s -> !s.isEmpty())
				.toList();
	}
}
