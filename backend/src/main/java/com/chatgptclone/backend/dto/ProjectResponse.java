package com.chatgptclone.backend.dto;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProjectResponse {

	private String id;
	private String name;
	private String description;
	private Instant createdAt;
	private Instant updatedAt;
	private int fileCount;

	@Builder.Default
	private List<FileResponse> files = new ArrayList<>();
}
