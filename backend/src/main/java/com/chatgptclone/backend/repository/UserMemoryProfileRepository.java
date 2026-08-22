package com.chatgptclone.backend.repository;

import java.util.Optional;

import org.springframework.data.mongodb.repository.MongoRepository;

import com.chatgptclone.backend.model.UserMemoryProfile;

public interface UserMemoryProfileRepository extends MongoRepository<UserMemoryProfile, String> {

	Optional<UserMemoryProfile> findByUserId(String userId);
}
