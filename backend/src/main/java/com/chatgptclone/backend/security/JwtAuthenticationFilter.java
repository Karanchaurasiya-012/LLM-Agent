package com.chatgptclone.backend.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.repository.UserRepository;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

	private final JwtService jwtService;
	private final UserRepository userRepository;

	public JwtAuthenticationFilter(JwtService jwtService, UserRepository userRepository) {
		this.jwtService = jwtService;
		this.userRepository = userRepository;
	}

	@Override
	protected void doFilterInternal(
			@NonNull HttpServletRequest request,
			@NonNull HttpServletResponse response,
			@NonNull FilterChain filterChain
	) throws ServletException, IOException {
		String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);

		if (authHeader == null || !authHeader.startsWith("Bearer ")) {
			filterChain.doFilter(request, response);
			return;
		}

		String token = authHeader.substring(7).trim();
		if (token.isEmpty()) {
			filterChain.doFilter(request, response);
			return;
		}

		try {
			if (SecurityContextHolder.getContext().getAuthentication() == null) {
				String userId = jwtService.extractUserId(token);
				userRepository.findById(userId).ifPresent(user -> {
					if (jwtService.isTokenValid(token, user) && user.isEnabled()) {
						setAuthentication(request, user);
					}
				});
			}
		} catch (Exception ex) {
			SecurityContextHolder.clearContext();
			writeUnauthorized(response);
			return;
		}

		filterChain.doFilter(request, response);
	}

	private void setAuthentication(HttpServletRequest request, User user) {
		UsernamePasswordAuthenticationToken authentication =
				new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities());
		authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
		SecurityContextHolder.getContext().setAuthentication(authentication);
	}

	@Override
	protected boolean shouldNotFilterErrorDispatch() {
		// Let Spring Boot's /error page render without re-validating JWT mid-stream.
		return true;
	}

	@Override
	protected boolean shouldNotFilterAsyncDispatch() {
		// Auth already enforced on the initial REQUEST dispatch for SSE/streaming.
		return true;
	}

	private void writeUnauthorized(HttpServletResponse response) throws IOException {
		if (response.isCommitted()) {
			return;
		}
		response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.getWriter().write(
				"{\"status\":401,\"error\":\"Unauthorized\",\"message\":\"Invalid or expired access token\"}"
		);
	}
}
