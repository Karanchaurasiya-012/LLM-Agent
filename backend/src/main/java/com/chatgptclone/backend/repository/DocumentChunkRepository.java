package com.chatgptclone.backend.repository;

import java.util.List;

import org.springframework.data.mongodb.repository.MongoRepository;

import com.chatgptclone.backend.model.DocumentChunk;

public interface DocumentChunkRepository extends MongoRepository<DocumentChunk, String> {

	List<DocumentChunk> findByProjectIdAndUserId(String projectId, String userId);

	void deleteByFileIdAndUserId(String fileId, String userId);

	void deleteByProjectIdAndUserId(String projectId, String userId);

	long countByFileIdAndUserId(String fileId, String userId);
}
