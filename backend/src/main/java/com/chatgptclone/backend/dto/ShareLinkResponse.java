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
public class ShareLinkResponse {
	private boolean enabled;
	private String shareToken;
	/** Path only, e.g. /share/{token} — frontend prefixes origin. */
	private String sharePath;
	private Instant sharedAt;
}
