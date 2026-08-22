package com.chatgptclone.backend.service;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import com.chatgptclone.backend.config.SsrfProperties;
import com.chatgptclone.backend.exception.BadRequestException;

/**
 * Blocks SSRF via custom provider baseUrl:
 * only http(s), no credentials-in-URL, no localhost/metadata/private targets
 * (unless explicitly allowed by config).
 */
@Service
public class SsrfGuardService {

	private static final String REJECT_MESSAGE =
			"This API URL is not allowed. Use a public http(s) endpoint "
					+ "(localhost, private network, and cloud metadata addresses are blocked).";

	private static final Set<String> BLOCKED_HOSTS = Set.of(
			"localhost",
			"localhost.localdomain",
			"metadata.google.internal",
			"metadata.goog",
			"metadata",
			"0.0.0.0",
			"[::]",
			"[::1]",
			"::1",
			"::"
	);

	private final SsrfProperties properties;

	public SsrfGuardService(SsrfProperties properties) {
		this.properties = properties;
	}

	/** Validate + normalize a provider base URL before saving. */
	public String validateAndNormalizeBaseUrl(String rawUrl) {
		if (!StringUtils.hasText(rawUrl)) {
			throw new BadRequestException("Enter a valid API base URL");
		}

		String trimmed = rawUrl.trim();
		while (trimmed.endsWith("/") && trimmed.length() > "https://x".length()) {
			trimmed = trimmed.substring(0, trimmed.length() - 1);
		}

		URI uri = parseUri(trimmed);
		assertUriShape(uri);
		assertHostSafe(uri.getHost());
		return trimmed;
	}

	/** Re-check any outbound URL right before the HTTP call (DNS rebinding defense). */
	public void assertOutboundUrlSafe(String url) {
		if (!StringUtils.hasText(url)) {
			throw new BadRequestException(REJECT_MESSAGE);
		}
		URI uri = parseUri(url.trim());
		assertUriShape(uri);
		assertHostSafe(uri.getHost());
	}

	private URI parseUri(String value) {
		try {
			URI uri = new URI(value);
			if (!uri.isAbsolute()) {
				throw new BadRequestException("API base URL must be absolute (start with http:// or https://)");
			}
			return uri;
		} catch (URISyntaxException ex) {
			throw new BadRequestException("Enter a valid API base URL");
		}
	}

	private void assertUriShape(URI uri) {
		String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
		if (!scheme.equals("http") && !scheme.equals("https")) {
			throw new BadRequestException("API base URL must start with http:// or https://");
		}
		if (StringUtils.hasText(uri.getUserInfo())) {
			throw new BadRequestException("API base URL must not include username or password");
		}
		if (!StringUtils.hasText(uri.getHost())) {
			throw new BadRequestException("API base URL must include a valid host");
		}
		// Reject odd forms like http://example.com#@evil.com that confuse some parsers.
		if (uri.getRawFragment() != null && uri.getRawFragment().contains("@")) {
			throw new BadRequestException(REJECT_MESSAGE);
		}
	}

	private void assertHostSafe(String rawHost) {
		String host = normalizeHost(rawHost);
		if (!StringUtils.hasText(host)) {
			throw new BadRequestException("API base URL must include a valid host");
		}

		if (BLOCKED_HOSTS.contains(host) || host.endsWith(".localhost") || host.endsWith(".local")) {
			if (!(properties.isAllowLoopback() && isLoopbackHostname(host))) {
				throw new BadRequestException(REJECT_MESSAGE);
			}
		}

		// Always block cloud metadata hostnames, even if loopback is allowed.
		if (host.contains("metadata.google") || host.equals("metadata") || host.endsWith(".internal")) {
			throw new BadRequestException(REJECT_MESSAGE);
		}

		InetAddress[] addresses;
		try {
			addresses = InetAddress.getAllByName(host);
		} catch (UnknownHostException ex) {
			throw new BadRequestException("Could not resolve host for API URL: " + host);
		}

		if (addresses == null || addresses.length == 0) {
			throw new BadRequestException("Could not resolve host for API URL: " + host);
		}

		for (InetAddress address : addresses) {
			if (isBlockedAddress(address)) {
				throw new BadRequestException(REJECT_MESSAGE);
			}
		}
	}

	private boolean isBlockedAddress(InetAddress address) {
		if (address.isAnyLocalAddress() || address.isMulticastAddress()) {
			return true;
		}
		if (address.isLinkLocalAddress()) {
			// Covers 169.254.169.254 cloud metadata and similar.
			return true;
		}
		if (address.isLoopbackAddress()) {
			return !properties.isAllowLoopback();
		}
		if (address.isSiteLocalAddress()) {
			return !properties.isAllowPrivateNetworks();
		}
		// Unique local IPv6 (fc00::/7) — InetAddress may not mark as site-local on all JDKs.
		byte[] bytes = address.getAddress();
		if (bytes.length == 16 && (bytes[0] & 0xfe) == 0xfc) {
			return !properties.isAllowPrivateNetworks();
		}
		return false;
	}

	private static String normalizeHost(String host) {
		String value = host.trim().toLowerCase(Locale.ROOT);
		if (value.startsWith("[") && value.endsWith("]") && value.length() > 2) {
			value = value.substring(1, value.length() - 1);
		}
		// Strip trailing dot from FQDN.
		if (value.endsWith(".") && value.length() > 1) {
			value = value.substring(0, value.length() - 1);
		}
		return value;
	}

	private static boolean isLoopbackHostname(String host) {
		return host.equals("localhost")
				|| host.equals("localhost.localdomain")
				|| host.endsWith(".localhost")
				|| host.equals("127.0.0.1")
				|| host.equals("::1");
	}
}
