package com.chatgptclone.backend.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.chatgptclone.backend.config.SsrfProperties;
import com.chatgptclone.backend.exception.BadRequestException;

class SsrfGuardServiceTest {

	private SsrfGuardService guard(boolean loopback, boolean privateNetworks) {
		SsrfProperties props = new SsrfProperties();
		props.setAllowLoopback(loopback);
		props.setAllowPrivateNetworks(privateNetworks);
		return new SsrfGuardService(props);
	}

	@Test
	void allowsPublicHttps() {
		String url = guard(false, false).validateAndNormalizeBaseUrl("https://openrouter.ai/api/v1/");
		assertEquals("https://openrouter.ai/api/v1", url);
	}

	@Test
	void rejectsLocalhostByDefault() {
		BadRequestException ex = assertThrows(
				BadRequestException.class,
				() -> guard(false, false).validateAndNormalizeBaseUrl("http://127.0.0.1:11434/v1")
		);
		assertTrue(ex.getMessage().toLowerCase().contains("not allowed"));
	}

	@Test
	void allowsLoopbackWhenConfigured() {
		assertDoesNotThrow(
				() -> guard(true, false).validateAndNormalizeBaseUrl("http://127.0.0.1:11434/v1")
		);
	}

	@Test
	void rejectsMetadataIp() {
		assertThrows(
				BadRequestException.class,
				() -> guard(true, true).validateAndNormalizeBaseUrl("http://169.254.169.254/latest/meta-data")
		);
	}

	@Test
	void rejectsUserInfoInUrl() {
		assertThrows(
				BadRequestException.class,
				() -> guard(false, false).validateAndNormalizeBaseUrl("https://user:pass@api.openai.com/v1")
		);
	}

	@Test
	void rejectsNonHttpSchemes() {
		assertThrows(
				BadRequestException.class,
				() -> guard(false, false).validateAndNormalizeBaseUrl("ftp://example.com/v1")
		);
	}
}
