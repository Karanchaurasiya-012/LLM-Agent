package com.chatgptclone.backend.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * One document per user — efficient inject (single indexed read) and atomic CRUD.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "user_memory_profiles")
public class UserMemoryProfile {

	@Id
	private String id;

	@Indexed(unique = true)
	private String userId;

	/**
	 * When false, memories are kept but not injected into chat prompts.
	 */
	@Builder.Default
	private boolean enabled = true;

	@Builder.Default
	private List<MemoryEntry> entries = new ArrayList<>();

	@CreatedDate
	private Instant createdAt;

	@LastModifiedDate
	private Instant updatedAt;
}
