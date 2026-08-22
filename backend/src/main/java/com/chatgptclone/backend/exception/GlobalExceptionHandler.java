package com.chatgptclone.backend.exception;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import com.chatgptclone.backend.dto.ApiErrorResponse;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;

@RestControllerAdvice
public class GlobalExceptionHandler {

	@ExceptionHandler(MethodArgumentNotValidException.class)
	public ResponseEntity<ApiErrorResponse> handleValidation(
			MethodArgumentNotValidException ex,
			HttpServletRequest request
	) {
		Map<String, String> fieldErrors = new LinkedHashMap<>();
		for (FieldError error : ex.getBindingResult().getFieldErrors()) {
			fieldErrors.putIfAbsent(error.getField(), error.getDefaultMessage());
		}

		return build(
				HttpStatus.BAD_REQUEST,
				"Validation failed",
				"One or more fields are invalid",
				request.getRequestURI(),
				fieldErrors,
				null
		);
	}

	@ExceptionHandler(ConstraintViolationException.class)
	public ResponseEntity<ApiErrorResponse> handleConstraintViolation(
			ConstraintViolationException ex,
			HttpServletRequest request
	) {
		List<String> details = ex.getConstraintViolations().stream()
				.map(v -> v.getPropertyPath() + ": " + v.getMessage())
				.collect(Collectors.toList());

		return build(
				HttpStatus.BAD_REQUEST,
				"Validation failed",
				"Request constraints were violated",
				request.getRequestURI(),
				null,
				details
		);
	}

	@ExceptionHandler(ConflictException.class)
	public ResponseEntity<ApiErrorResponse> handleConflict(
			ConflictException ex,
			HttpServletRequest request
	) {
		return build(
				HttpStatus.CONFLICT,
				"Conflict",
				ex.getMessage(),
				request.getRequestURI(),
				null,
				null
		);
	}

	@ExceptionHandler(BadRequestException.class)
	public ResponseEntity<ApiErrorResponse> handleBadRequest(
			BadRequestException ex,
			HttpServletRequest request
	) {
		return build(
				HttpStatus.BAD_REQUEST,
				"Bad Request",
				ex.getMessage(),
				request.getRequestURI(),
				null,
				null
		);
	}

	@ExceptionHandler(ForbiddenException.class)
	public ResponseEntity<ApiErrorResponse> handleForbidden(
			ForbiddenException ex,
			HttpServletRequest request
	) {
		return build(
				HttpStatus.FORBIDDEN,
				"Forbidden",
				ex.getMessage(),
				request.getRequestURI(),
				null,
				null
		);
	}

	@ExceptionHandler(RateLimitExceededException.class)
	public ResponseEntity<ApiErrorResponse> handleRateLimit(
			RateLimitExceededException ex,
			HttpServletRequest request
	) {
		return build(
				HttpStatus.TOO_MANY_REQUESTS,
				"Too Many Requests",
				ex.getMessage(),
				request.getRequestURI(),
				null,
				null
		);
	}

	@ExceptionHandler({BadCredentialsException.class, AuthenticationException.class})
	public ResponseEntity<ApiErrorResponse> handleAuth(
			AuthenticationException ex,
			HttpServletRequest request
	) {
		return build(
				HttpStatus.UNAUTHORIZED,
				"Unauthorized",
				"Invalid email or password",
				request.getRequestURI(),
				null,
				null
		);
	}

	@ExceptionHandler(DisabledException.class)
	public ResponseEntity<ApiErrorResponse> handleDisabled(
			DisabledException ex,
			HttpServletRequest request
	) {
		return build(
				HttpStatus.FORBIDDEN,
				"Forbidden",
				"This account has been disabled",
				request.getRequestURI(),
				null,
				null
		);
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	public ResponseEntity<ApiErrorResponse> handleUnreadable(
			HttpMessageNotReadableException ex,
			HttpServletRequest request
	) {
		return build(
				HttpStatus.BAD_REQUEST,
				"Bad Request",
				"Request body is missing or malformed",
				request.getRequestURI(),
				null,
				null
		);
	}

	@ExceptionHandler(HttpRequestMethodNotSupportedException.class)
	public ResponseEntity<ApiErrorResponse> handleMethodNotSupported(
			HttpRequestMethodNotSupportedException ex,
			HttpServletRequest request
	) {
		return build(
				HttpStatus.METHOD_NOT_ALLOWED,
				"Method Not Allowed",
				ex.getMessage(),
				request.getRequestURI(),
				null,
				null
		);
	}

	@ExceptionHandler(NotFoundException.class)
	public ResponseEntity<ApiErrorResponse> handleNotFoundCustom(
			NotFoundException ex,
			HttpServletRequest request
	) {
		return build(
				HttpStatus.NOT_FOUND,
				"Not Found",
				ex.getMessage(),
				request.getRequestURI(),
				null,
				null
		);
	}

	@ExceptionHandler(NoResourceFoundException.class)
	public ResponseEntity<ApiErrorResponse> handleNotFound(
			NoResourceFoundException ex,
			HttpServletRequest request
	) {
		return build(
				HttpStatus.NOT_FOUND,
				"Not Found",
				"The requested resource was not found",
				request.getRequestURI(),
				null,
				null
		);
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<ApiErrorResponse> handleGeneric(
			Exception ex,
			HttpServletRequest request
	) {
		return build(
				HttpStatus.INTERNAL_SERVER_ERROR,
				"Internal Server Error",
				"Something went wrong. Please try again later.",
				request.getRequestURI(),
				null,
				null
		);
	}

	private ResponseEntity<ApiErrorResponse> build(
			HttpStatus status,
			String error,
			String message,
			String path,
			Map<String, String> fieldErrors,
			List<String> details
	) {
		ApiErrorResponse body = ApiErrorResponse.builder()
				.timestamp(Instant.now())
				.status(status.value())
				.error(error)
				.message(message)
				.path(path)
				.fieldErrors(fieldErrors)
				.details(details)
				.build();
		// Chat endpoints request text/event-stream; force JSON so clients can parse errors.
		return ResponseEntity.status(status)
				.contentType(MediaType.APPLICATION_JSON)
				.body(body);
	}
}
