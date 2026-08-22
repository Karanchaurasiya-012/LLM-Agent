package com.chatgptclone.backend.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.mongodb.repository.MongoRepository;

import com.chatgptclone.backend.model.UploadedFile;

public interface UploadedFileRepository extends MongoRepository<UploadedFile, String> {

	Optional<UploadedFile> findByIdAndUserId(String id, String userId);

	List<UploadedFile> findByUserIdAndIdIn(String userId, Collection<String> ids);

	List<UploadedFile> findByUserIdAndProjectIdOrderByCreatedAtDesc(String userId, String projectId);

	Optional<UploadedFile> findByIdAndUserIdAndProjectId(String id, String userId, String projectId);

	long countByUserIdAndProjectId(String userId, String projectId);
}
