package com.chatgptclone.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

@Data
@ConfigurationProperties(prefix = "app.rag")
public class RagProperties {

	/**
	 * When false, falls back to legacy full-file dump only.
	 */
	private boolean enabled = true;

	/**
	 * Preferred embedding model id for OpenAI-compatible /embeddings.
	 * Empty = auto-detect from provider URL.
	 */
	private String embeddingModel = "";

	private int chunkSize = 900;

	private int chunkOverlap = 120;

	private int topK = 8;

	/**
	 * If total extractable project text is under this, inject all text (no retrieval).
	 */
	private int fullInjectMaxChars = 12_000;

	/**
	 * Soft cap for retrieved context size.
	 */
	private int maxContextChars = 14_000;

	private int maxChunksPerFile = 200;
}
