package com.chatgptclone.backend.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MemoryProfileResponse {

	private boolean enabled;
	private List<MemoryEntryResponse> entries;
	private int maxEntries;
	private int maxContentLength;
}
