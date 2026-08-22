package com.chatgptclone.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.ssrf")
public class SsrfProperties {

	/**
	 * Allow 127.0.0.1 / ::1 for local providers like Ollama.
	 * Keep false in production.
	 */
	private boolean allowLoopback = false;

	/**
	 * Allow RFC1918 private ranges (10/8, 172.16/12, 192.168/16).
	 * Keep false in production.
	 */
	private boolean allowPrivateNetworks = false;

	public boolean isAllowLoopback() {
		return allowLoopback;
	}

	public void setAllowLoopback(boolean allowLoopback) {
		this.allowLoopback = allowLoopback;
	}

	public boolean isAllowPrivateNetworks() {
		return allowPrivateNetworks;
	}

	public void setAllowPrivateNetworks(boolean allowPrivateNetworks) {
		this.allowPrivateNetworks = allowPrivateNetworks;
	}
}
