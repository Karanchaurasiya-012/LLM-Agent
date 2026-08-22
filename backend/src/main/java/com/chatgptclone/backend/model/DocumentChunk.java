package com.chatgptclone.backend.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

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
@Document(collection = "document_chunks")
@CompoundIndex(name = "project_file_chunk", def = "{'projectId': 1, 'fileId': 1, 'chunkIndex': 1}", unique = true)
public class DocumentChunk {

	@Id
	private String id;

	@Indexed
	private String userId;

	@Indexed
	private String projectId;

	@Indexed
	private String fileId;

	private String fileName;

	private int chunkIndex;

	private String text;

	/**
	 * Dense embedding when provider supports /embeddings; empty when keyword-only.
	 */
	@Builder.Default
	private List<Double> embedding = new ArrayList<>();

	private String embeddingModel;

	@CreatedDate
	private Instant createdAt;

	@LastModifiedDate
	private Instant updatedAt;
}
