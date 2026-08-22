package com.chatgptclone.backend.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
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
@Document(collection = "messages")
public class ChatMessage {

	@Id
	private String id;

	@Indexed
	private String conversationId;

	@Indexed
	private String userId;

	/**
	 * user | assistant | system
	 */
	private String role;

	private String content;

	@Builder.Default
	private List<MessageAttachment> attachments = new ArrayList<>();

	@CreatedDate
	private Instant createdAt;
}
