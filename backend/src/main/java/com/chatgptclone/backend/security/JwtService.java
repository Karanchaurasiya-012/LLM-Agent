package com.chatgptclone.backend.security;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Map;

import javax.crypto.SecretKey;

import org.springframework.stereotype.Service;

import com.chatgptclone.backend.config.JwtProperties;
import com.chatgptclone.backend.model.User;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

@Service
public class JwtService {

	private final JwtProperties jwtProperties;
	private final SecretKey secretKey;

	public JwtService(JwtProperties jwtProperties) {
		this.jwtProperties = jwtProperties;
		byte[] keyBytes = jwtProperties.getSecret().getBytes(StandardCharsets.UTF_8);
		if (keyBytes.length < 32) {
			throw new IllegalStateException("app.jwt.secret must be at least 32 bytes");
		}
		this.secretKey = Keys.hmacShaKeyFor(keyBytes);
	}

	public String generateToken(User user) {
		Date now = new Date();
		Date expiry = new Date(now.getTime() + jwtProperties.getExpirationMs());

		String role = user.isAdmin() ? User.ROLE_ADMIN : User.ROLE_USER;
		return Jwts.builder()
				.subject(user.getId())
				.claims(Map.of(
						"email", user.getEmail(),
						"fullName", user.getFullName() == null ? "" : user.getFullName(),
						"role", role
				))
				.issuedAt(now)
				.expiration(expiry)
				.signWith(secretKey)
				.compact();
	}

	public String extractUserId(String token) {
		return parseClaims(token).getSubject();
	}

	public boolean isTokenValid(String token, User user) {
		try {
			Claims claims = parseClaims(token);
			String userId = claims.getSubject();
			return userId != null
					&& userId.equals(user.getId())
					&& claims.getExpiration().after(new Date());
		} catch (JwtException | IllegalArgumentException ex) {
			return false;
		}
	}

	public boolean isExpired(String token) {
		try {
			return parseClaims(token).getExpiration().before(new Date());
		} catch (ExpiredJwtException ex) {
			return true;
		} catch (JwtException | IllegalArgumentException ex) {
			return true;
		}
	}

	private Claims parseClaims(String token) {
		return Jwts.parser()
				.verifyWith(secretKey)
				.build()
				.parseSignedClaims(token)
				.getPayload();
	}

	public long getExpirationMs() {
		return jwtProperties.getExpirationMs();
	}
}
