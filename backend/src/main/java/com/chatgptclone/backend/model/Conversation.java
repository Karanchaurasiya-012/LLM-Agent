package com.chatgptclone.backend.model;

import java.time.Instant;

import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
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
@Document(collection = "conversations")
public class Conversation {

	@Id
	private String id;

	@Indexed
	private String userId;

	/**
	 * When set, this chat belongs to a project workspace.
	 */
	@Indexed
	private String projectId;

	private String title;

	private String customModelId;

	private String providerName;

	private String modelName;

	/**
	 * Opaque public share token. Null when sharing is off.
	 */
	@Indexed(unique = true, sparse = true)
	private String shareToken;

	@Builder.Default
	private boolean shareEnabled = false;

	private Instant sharedAt;

	@CreatedDate
	private Instant createdAt;

	@LastModifiedDate
	private Instant updatedAt;
}
