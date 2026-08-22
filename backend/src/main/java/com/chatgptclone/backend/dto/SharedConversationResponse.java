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
public class SharedConversationResponse {
	private String title;
	private Instant sharedAt;
	private List<MessageResponse> messages;
}
