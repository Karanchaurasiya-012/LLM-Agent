package com.chatgptclone.backend.repository;

import java.util.List;

import org.springframework.data.mongodb.repository.MongoRepository;

import com.chatgptclone.backend.model.ChatMessage;

public interface ChatMessageRepository extends MongoRepository<ChatMessage, String> {

	List<ChatMessage> findByConversationIdAndUserIdOrderByCreatedAtAsc(String conversationId, String userId);

	List<ChatMessage> findByConversationIdOrderByCreatedAtAsc(String conversationId);

	void deleteByConversationIdAndUserId(String conversationId, String userId);
}
