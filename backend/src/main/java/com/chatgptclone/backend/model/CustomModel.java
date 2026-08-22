package com.chatgptclone.backend.model;

import java.time.Instant;

import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "custom_models")
@CompoundIndex(name = "user_baseUrl_unique", def = "{'userId': 1, 'baseUrl': 1}", unique = true)
public class CustomModel {

	@Id
	private String id;

	@Indexed
	private String userId;

	private String name;

	private String baseUrl;

	/**
	 * Optional API key for providers that require auth.
	 * Stored encrypted at rest as {@code enc:v1:...} (see {@code SecretCryptoService}).
	 */
	private String apiKey;

	@CreatedDate
	private Instant createdAt;

	@LastModifiedDate
	private Instant updatedAt;
}
