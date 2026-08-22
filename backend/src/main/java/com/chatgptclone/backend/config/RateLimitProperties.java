package com.chatgptclone.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.rate-limit")
public class RateLimitProperties {

	private int authPerMinute = 20;
	private int chatPerMinute = 30;

	public int getAuthPerMinute() {
		return authPerMinute > 0 ? authPerMinute : 20;
	}

	public void setAuthPerMinute(int authPerMinute) {
		this.authPerMinute = authPerMinute;
	}

	public int getChatPerMinute() {
		return chatPerMinute > 0 ? chatPerMinute : 30;
	}

	public void setChatPerMinute(int chatPerMinute) {
		this.chatPerMinute = chatPerMinute;
	}
}
