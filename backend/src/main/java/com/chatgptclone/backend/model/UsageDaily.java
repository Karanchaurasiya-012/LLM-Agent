package com.chatgptclone.backend.model;

import java.time.Instant;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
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
@Document(collection = "usage_daily")
@CompoundIndex(name = "owner_user_day_unique", def = "{'ownerAdminId': 1, 'userId': 1, 'day': 1}", unique = true)
public class UsageDaily {

	@Id
	private String id;

	@Indexed
	private String ownerAdminId;

	@Indexed
	private String userId;

	/** UTC day key yyyy-MM-dd */
	@Indexed
	private String day;

	@Builder.Default
	private long promptTokens = 0;

	@Builder.Default
	private long completionTokens = 0;

	@Builder.Default
	private long totalTokens = 0;

	@Builder.Default
	private long requestCount = 0;

	private Instant updatedAt;
}
