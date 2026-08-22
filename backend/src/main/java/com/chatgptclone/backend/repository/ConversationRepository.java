package com.chatgptclone.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.mongodb.repository.MongoRepository;

import com.chatgptclone.backend.model.Conversation;

public interface ConversationRepository extends MongoRepository<Conversation, String> {

	List<Conversation> findByUserIdOrderByUpdatedAtDesc(String userId);

	List<Conversation> findByUserIdAndProjectIdOrderByUpdatedAtDesc(String userId, String projectId);

	List<Conversation> findByUserIdAndProjectIdIsNullOrderByUpdatedAtDesc(String userId);

	Optional<Conversation> findByIdAndUserId(String id, String userId);

	Optional<Conversation> findByShareTokenAndShareEnabledTrue(String shareToken);
}
