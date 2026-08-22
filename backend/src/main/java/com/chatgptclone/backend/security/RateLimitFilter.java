package com.chatgptclone.backend.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.chatgptclone.backend.exception.RateLimitExceededException;
import com.chatgptclone.backend.service.RateLimitService;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
public class RateLimitFilter extends OncePerRequestFilter {

	private final RateLimitService rateLimitService;

	public RateLimitFilter(RateLimitService rateLimitService) {
		this.rateLimitService = rateLimitService;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		String path = request.getRequestURI();
		String method = request.getMethod();
		if ("POST".equalsIgnoreCase(method)
				&& (path.equals("/api/auth/login")
				|| path.equals("/api/auth/signup")
				|| path.matches("/api/invites/[^/]+/join"))) {
			return false;
		}
		if ("POST".equalsIgnoreCase(method)
				&& (path.equals("/api/chat/stream")
				|| path.equals("/api/chat/regenerate")
				|| path.equals("/api/chat/edit-resend")
				|| path.equals("/api/images/generate"))) {
			return false;
		}
		return true;
	}

	@Override
	protected void doFilterInternal(
			HttpServletRequest request,
			HttpServletResponse response,
			FilterChain filterChain
	) throws ServletException, IOException {
		String path = request.getRequestURI();
		String clientKey = clientKey(request);

		try {
			if (path.startsWith("/api/auth/")) {
				rateLimitService.checkAuth(clientKey);
			} else {
				rateLimitService.checkChat(clientKey);
			}
			filterChain.doFilter(request, response);
		} catch (RateLimitExceededException ex) {
			response.setStatus(429);
			response.setCharacterEncoding(StandardCharsets.UTF_8.name());
			response.setContentType(MediaType.APPLICATION_JSON_VALUE);
			String safeMessage = ex.getMessage() == null
					? "Too many requests"
					: ex.getMessage().replace("\"", "'");
			String body = "{\"status\":429,\"error\":\"Too Many Requests\",\"message\":\""
					+ safeMessage
					+ "\",\"path\":\""
					+ path.replace("\"", "'")
					+ "\"}";
			response.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8));
		}
	}

	private String clientKey(HttpServletRequest request) {
		String auth = request.getHeader("Authorization");
		if (auth != null && auth.startsWith("Bearer ") && auth.length() > 20) {
			return "tok:" + Integer.toHexString(auth.hashCode());
		}
		String forwarded = request.getHeader("X-Forwarded-For");
		if (forwarded != null && !forwarded.isBlank()) {
			return "ip:" + forwarded.split(",")[0].trim();
		}
		return "ip:" + request.getRemoteAddr();
	}
}
