package com.chatgptclone.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.mongodb.repository.MongoRepository;

import com.chatgptclone.backend.model.CustomModel;

public interface CustomModelRepository extends MongoRepository<CustomModel, String> {

	List<CustomModel> findByUserIdOrderByCreatedAtDesc(String userId);

	Optional<CustomModel> findByIdAndUserId(String id, String userId);

	boolean existsByUserIdAndBaseUrlIgnoreCase(String userId, String baseUrl);

	boolean existsByUserIdAndBaseUrlIgnoreCaseAndIdNot(String userId, String baseUrl, String id);
}
