package com.chatgptclone.backend.service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import com.chatgptclone.backend.config.CryptoProperties;
import com.chatgptclone.backend.config.JwtProperties;
import com.chatgptclone.backend.exception.BadRequestException;

/**
 * AES-GCM encryption for secrets at rest (provider API keys).
 * Ciphertext is stored as: enc:v1:&lt;base64(iv + ciphertext)&gt;
 * Legacy plaintext values are returned as-is from {@link #decrypt(String)}.
 */
@Service
public class SecretCryptoService {

	private static final String PREFIX = "enc:v1:";
	private static final int IV_LENGTH = 12;
	private static final int TAG_BITS = 128;

	private final byte[] keyBytes;
	private final SecureRandom secureRandom = new SecureRandom();

	public SecretCryptoService(CryptoProperties cryptoProperties, JwtProperties jwtProperties) {
		String secret = cryptoProperties.getSecret();
		if (!StringUtils.hasText(secret)) {
			secret = jwtProperties.getSecret();
		}
		if (!StringUtils.hasText(secret)) {
			throw new IllegalStateException("app.crypto.secret or app.jwt.secret must be configured");
		}
		this.keyBytes = deriveKey(secret.trim());
	}

	public boolean isEncrypted(String value) {
		return value != null && value.startsWith(PREFIX);
	}

	public String encrypt(String plaintext) {
		if (plaintext == null || plaintext.isBlank()) {
			return plaintext;
		}
		if (isEncrypted(plaintext)) {
			return plaintext;
		}
		try {
			byte[] iv = new byte[IV_LENGTH];
			secureRandom.nextBytes(iv);

			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(keyBytes, "AES"), new GCMParameterSpec(TAG_BITS, iv));
			byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));

			ByteBuffer buffer = ByteBuffer.allocate(iv.length + ciphertext.length);
			buffer.put(iv);
			buffer.put(ciphertext);
			return PREFIX + Base64.getEncoder().encodeToString(buffer.array());
		} catch (Exception ex) {
			throw new BadRequestException("Could not encrypt API key");
		}
	}

	public String decrypt(String value) {
		if (value == null || value.isBlank()) {
			return value;
		}
		if (!isEncrypted(value)) {
			return value;
		}
		try {
			byte[] raw = Base64.getDecoder().decode(value.substring(PREFIX.length()));
			if (raw.length <= IV_LENGTH) {
				throw new BadRequestException("Stored API key is corrupt");
			}
			byte[] iv = Arrays.copyOfRange(raw, 0, IV_LENGTH);
			byte[] ciphertext = Arrays.copyOfRange(raw, IV_LENGTH, raw.length);

			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(keyBytes, "AES"), new GCMParameterSpec(TAG_BITS, iv));
			byte[] plain = cipher.doFinal(ciphertext);
			return new String(plain, StandardCharsets.UTF_8);
		} catch (BadRequestException ex) {
			throw ex;
		} catch (Exception ex) {
			throw new BadRequestException("Could not decrypt API key — check app.crypto.secret");
		}
	}

	private static byte[] deriveKey(String secret) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			return digest.digest(secret.getBytes(StandardCharsets.UTF_8));
		} catch (Exception ex) {
			throw new IllegalStateException("Unable to derive crypto key", ex);
		}
	}
}
