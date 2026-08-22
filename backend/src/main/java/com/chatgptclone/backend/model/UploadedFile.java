package com.chatgptclone.backend.model;

import java.time.Instant;

import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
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
@Document(collection = "uploads")
public class UploadedFile {

	@Id
	private String id;

	@Indexed
	private String userId;

	/**
	 * When set, this file belongs to a project knowledge base (not a one-off chat attachment).
	 */
	@Indexed
	private String projectId;

	private String originalName;
	private String storedName;
	private String contentType;
	private long sizeBytes;
	private String kind;
	private String absolutePath;

	@CreatedDate
	private Instant createdAt;
}
