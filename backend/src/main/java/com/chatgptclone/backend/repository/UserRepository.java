package com.chatgptclone.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.mongodb.repository.MongoRepository;

import com.chatgptclone.backend.model.User;

public interface UserRepository extends MongoRepository<User, String> {

	Optional<User> findByEmailIgnoreCase(String email);

	boolean existsByEmailIgnoreCase(String email);

	boolean existsByRoleIgnoreCase(String role);

	long countByRoleIgnoreCase(String role);

	List<User> findByOwnerAdminIdOrderByCreatedAtDesc(String ownerAdminId);

	Optional<User> findByIdAndOwnerAdminId(String id, String ownerAdminId);

	List<User> findByRoleIgnoreCaseAndOwnerAdminIdIsNull(String role);
}
