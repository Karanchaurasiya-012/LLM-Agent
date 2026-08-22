package com.chatgptclone.backend.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import com.chatgptclone.backend.dto.MemoryEntryRequest;
import com.chatgptclone.backend.dto.MemoryEntryResponse;
import com.chatgptclone.backend.dto.MemoryProfileResponse;
import com.chatgptclone.backend.exception.BadRequestException;
import com.chatgptclone.backend.exception.NotFoundException;
import com.chatgptclone.backend.model.MemoryEntry;
import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.model.UserMemoryProfile;
import com.chatgptclone.backend.repository.UserMemoryProfileRepository;

@Service
public class MemoryService {

	public static final int MAX_ENTRIES = 50;
	public static final int MAX_CONTENT_LENGTH = 500;
	/** Soft cap so memory never crowds out chat history / project context. */
	public static final int MAX_INJECT_CHARS = 4000;

	private final UserMemoryProfileRepository repository;

	public MemoryService(UserMemoryProfileRepository repository) {
		this.repository = repository;
	}

	public MemoryProfileResponse getProfile(User user) {
		UserMemoryProfile profile = getOrCreate(user);
		return toResponse(profile);
	}

	public MemoryProfileResponse setEnabled(User user, boolean enabled) {
		UserMemoryProfile profile = getOrCreate(user);
		profile.setEnabled(enabled);
		return toResponse(repository.save(profile));
	}

	public MemoryProfileResponse addEntry(User user, MemoryEntryRequest request) {
		String content = normalizeContent(request.getContent());
		UserMemoryProfile profile = getOrCreate(user);
		List<MemoryEntry> entries = mutableEntries(profile);

		if (entries.size() >= MAX_ENTRIES) {
			throw new BadRequestException(
					"Memory limit reached (" + MAX_ENTRIES + "). Delete an older memory first."
			);
		}
		if (containsDuplicate(entries, content, null)) {
			throw new BadRequestException("This memory already exists");
		}

		Instant now = Instant.now();
		entries.add(MemoryEntry.builder()
				.id(UUID.randomUUID().toString())
				.content(content)
				.createdAt(now)
				.updatedAt(now)
				.build());
		profile.setEntries(entries);
		return toResponse(repository.save(profile));
	}

	public MemoryProfileResponse updateEntry(User user, String entryId, MemoryEntryRequest request) {
		String content = normalizeContent(request.getContent());
		UserMemoryProfile profile = getOrCreate(user);
		List<MemoryEntry> entries = mutableEntries(profile);

		MemoryEntry target = findEntry(entries, entryId);
		if (containsDuplicate(entries, content, entryId)) {
			throw new BadRequestException("This memory already exists");
		}

		target.setContent(content);
		target.setUpdatedAt(Instant.now());
		profile.setEntries(entries);
		return toResponse(repository.save(profile));
	}

	public MemoryProfileResponse deleteEntry(User user, String entryId) {
		UserMemoryProfile profile = getOrCreate(user);
		List<MemoryEntry> entries = mutableEntries(profile);
		boolean removed = entries.removeIf(entry -> entryId.equals(entry.getId()));
		if (!removed) {
			throw new NotFoundException("Memory not found");
		}
		profile.setEntries(entries);
		return toResponse(repository.save(profile));
	}

	public MemoryProfileResponse clearAll(User user) {
		UserMemoryProfile profile = getOrCreate(user);
		profile.setEntries(new ArrayList<>());
		return toResponse(repository.save(profile));
	}

	/**
	 * Active memory lines for this user (newest first), or empty when off/missing.
	 */
	public List<String> listActiveMemoryLines(User user) {
		if (user == null || user.getId() == null || user.getId().isBlank()) {
			return List.of();
		}

		UserMemoryProfile profile = repository.findByUserId(user.getId()).orElse(null);
		if (profile == null || !profile.isEnabled()) {
			return List.of();
		}

		List<MemoryEntry> entries = profile.getEntries();
		if (entries == null || entries.isEmpty()) {
			return List.of();
		}

		List<String> lines = new ArrayList<>();
		int used = 0;
		List<MemoryEntry> ordered = entries.stream()
				.filter(entry -> entry != null && entry.getContent() != null && !entry.getContent().isBlank())
				.sorted(Comparator.comparing(
						MemoryEntry::getUpdatedAt,
						Comparator.nullsLast(Comparator.naturalOrder())
				).reversed())
				.toList();

		for (MemoryEntry entry : ordered) {
			String line = entry.getContent().trim();
			int next = used + line.length() + 1;
			if (next > MAX_INJECT_CHARS) {
				break;
			}
			lines.add(line);
			used = next;
		}
		return lines;
	}

	/**
	 * Builds a compact system prompt fragment for chat inject.
	 * Returns null when memory is off / empty — callers skip the system message.
	 */
	public String buildSystemContext(User user) {
		return buildSystemContextFromLines(listActiveMemoryLines(user));
	}

	public String buildSystemContextFromLines(List<String> lines) {
		if (lines == null || lines.isEmpty()) {
			return null;
		}

		StringBuilder body = new StringBuilder();
		for (String line : lines) {
			if (body.length() > 0) {
				body.append('\n');
			}
			body.append("- ").append(line);
		}

		// Strong, explicit wording — soft "don't mention" phrasing caused small/local
		// models to ignore memory on questions like "what is my name?".
		return """
				You have persistent memory about this user. Treat these facts as true \
				and already known. When the user asks about themselves (name, preferences, \
				language, work, etc.), answer from this memory first. Do not say you do not \
				know if the answer is present here.

				User memory:
				%s
				""".formatted(body);
	}

	/**
	 * Compact reminder prepended to the latest user turn for providers/models that
	 * weakly follow system messages (common with small local models).
	 */
	public String buildUserTurnPrefixFromLines(List<String> lines) {
		if (lines == null || lines.isEmpty()) {
			return null;
		}
		String joined = String.join("; ", lines);
		if (joined.length() > 800) {
			joined = joined.substring(0, 800);
		}
		return "[Known about user: " + joined + "]\n\n";
	}

	private UserMemoryProfile getOrCreate(User user) {
		return repository.findByUserId(user.getId()).orElseGet(() -> createProfile(user.getId()));
	}

	private UserMemoryProfile createProfile(String userId) {
		UserMemoryProfile profile = UserMemoryProfile.builder()
				.userId(userId)
				.enabled(true)
				.entries(new ArrayList<>())
				.build();
		try {
			return repository.save(profile);
		} catch (DuplicateKeyException ex) {
			return repository.findByUserId(userId)
					.orElseThrow(() -> new BadRequestException("Could not create memory profile"));
		}
	}

	private static List<MemoryEntry> mutableEntries(UserMemoryProfile profile) {
		List<MemoryEntry> entries = profile.getEntries();
		if (entries == null || entries.isEmpty()) {
			return new ArrayList<>();
		}
		return new ArrayList<>(entries);
	}

	private static MemoryEntry findEntry(List<MemoryEntry> entries, String entryId) {
		if (entryId == null || entryId.isBlank()) {
			throw new BadRequestException("Memory id is required");
		}
		return entries.stream()
				.filter(entry -> entryId.equals(entry.getId()))
				.findFirst()
				.orElseThrow(() -> new NotFoundException("Memory not found"));
	}

	private static boolean containsDuplicate(List<MemoryEntry> entries, String content, String exceptId) {
		String key = content.toLowerCase(Locale.ROOT);
		for (MemoryEntry entry : entries) {
			if (exceptId != null && exceptId.equals(entry.getId())) {
				continue;
			}
			if (entry.getContent() != null && entry.getContent().toLowerCase(Locale.ROOT).equals(key)) {
				return true;
			}
		}
		return false;
	}

	static String normalizeContent(String raw) {
		if (raw == null) {
			throw new BadRequestException("Memory content is required");
		}
		String cleaned = raw
				.replace('\u0000', ' ')
				.replaceAll("[\\p{Cntrl}&&[^\n\t]]", " ")
				.replaceAll("[ \\t\\x0B\\f\\r]+", " ")
				.replaceAll("\\n{3,}", "\n\n")
				.trim();
		if (cleaned.isEmpty()) {
			throw new BadRequestException("Memory content is required");
		}
		if (cleaned.length() > MAX_CONTENT_LENGTH) {
			throw new BadRequestException("Memory must be at most " + MAX_CONTENT_LENGTH + " characters");
		}
		return cleaned;
	}

	private MemoryProfileResponse toResponse(UserMemoryProfile profile) {
		List<MemoryEntryResponse> entries = mutableEntries(profile).stream()
				.sorted(Comparator.comparing(
						MemoryEntry::getUpdatedAt,
						Comparator.nullsLast(Comparator.naturalOrder())
				).reversed())
				.map(entry -> MemoryEntryResponse.builder()
						.id(entry.getId())
						.content(entry.getContent())
						.createdAt(entry.getCreatedAt())
						.updatedAt(entry.getUpdatedAt())
						.build())
				.toList();

		return MemoryProfileResponse.builder()
				.enabled(profile.isEnabled())
				.entries(entries)
				.maxEntries(MAX_ENTRIES)
				.maxContentLength(MAX_CONTENT_LENGTH)
				.build();
	}
}
