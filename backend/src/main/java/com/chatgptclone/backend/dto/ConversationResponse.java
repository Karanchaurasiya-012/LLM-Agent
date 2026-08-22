package com.chatgptclone.backend.dto;

import java.time.Instant;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ConversationResponse {

	private String id;
	private String title;
	private String projectId;
	private String customModelId;
	private String providerName;
	private String modelName;
	private Instant createdAt;
	private Instant updatedAt;
	private List<MessageResponse> messages;
}
