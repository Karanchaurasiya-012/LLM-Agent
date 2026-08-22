package com.chatgptclone.backend.dto;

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
public class UsageSummaryResponse {

	private String today;
	private String month;
	private long todayTokens;
	private long monthTokens;
	private long todayRequests;
	private long monthRequests;

	@Builder.Default
	private List<UsageUserRow> users = new ArrayList<>();

	@Data
	@Builder
	@NoArgsConstructor
	@AllArgsConstructor
	public static class UsageUserRow {
		private String userId;
		private String fullName;
		private String email;
		private String role;
		private long todayTokens;
		private long monthTokens;
		private long todayRequests;
		private long monthRequests;
		private long todayPromptTokens;
		private long todayCompletionTokens;
		private long monthPromptTokens;
		private long monthCompletionTokens;
	}
}
