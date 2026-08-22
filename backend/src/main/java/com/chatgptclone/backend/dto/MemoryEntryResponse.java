package com.chatgptclone.backend.dto;

import java.time.Instant;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MemoryEntryResponse {

	private String id;
	private String content;
	private Instant createdAt;
	private Instant updatedAt;
}
