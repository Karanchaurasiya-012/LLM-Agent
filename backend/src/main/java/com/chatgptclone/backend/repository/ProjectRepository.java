package com.chatgptclone.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.mongodb.repository.MongoRepository;

import com.chatgptclone.backend.model.Project;

public interface ProjectRepository extends MongoRepository<Project, String> {

	List<Project> findByUserIdOrderByUpdatedAtDesc(String userId);

	Optional<Project> findByIdAndUserId(String id, String userId);

	Optional<Project> findByUserIdAndNameIgnoreCase(String userId, String name);
}
