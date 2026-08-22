package com.chatgptclone.backend.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MessageAttachment {

	private String id;
	private String originalName;
	private String contentType;
	private long sizeBytes;
	/**
	 * image | audio | video | document | other
	 */
	private String kind;
}
