package com.chatgptclone.backend.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import com.chatgptclone.backend.dto.UsageSummaryResponse;
import com.chatgptclone.backend.exception.ForbiddenException;
import com.chatgptclone.backend.model.UsageDaily;
import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.repository.UsageDailyRepository;
import com.chatgptclone.backend.repository.UserRepository;

@Service
public class UsageService {

	private static final Logger log = LoggerFactory.getLogger(UsageService.class);
	private static final DateTimeFormatter DAY = DateTimeFormatter.ISO_LOCAL_DATE;

	private final UsageDailyRepository usageDailyRepository;
	private final UserRepository userRepository;

	public UsageService(UsageDailyRepository usageDailyRepository, UserRepository userRepository) {
		this.usageDailyRepository = usageDailyRepository;
		this.userRepository = userRepository;
	}

	public void recordChatUsage(User actor, long promptTokens, long completionTokens) {
		if (actor == null || actor.getId() == null || actor.getId().isBlank()) {
			log.warn("Skipping usage record: actor missing");
			return;
		}

		String ownerAdminId = actor.isAdmin()
				? actor.getId()
				: actor.getOwnerAdminId();
		if (ownerAdminId == null || ownerAdminId.isBlank()) {
			log.warn("Skipping usage record for user {}: no ownerAdminId", actor.getId());
			return;
		}

		long prompt = Math.max(0, promptTokens);
		long completion = Math.max(0, completionTokens);
		long total = prompt + completion;
		if (total <= 0) {
			log.warn("Skipping usage record for user {}: zero tokens", actor.getId());
			return;
		}

		String day = LocalDate.now(ZoneId.systemDefault()).format(DAY);
		try {
			upsertUsage(ownerAdminId, actor.getId(), day, prompt, completion, total);
			log.info(
					"Recorded usage owner={} user={} day={} prompt={} completion={} total={}",
					ownerAdminId,
					actor.getId(),
					day,
					prompt,
					completion,
					total
			);
		} catch (Exception ex) {
			// One retry covers unique-index races on first write for the day.
			try {
				upsertUsage(ownerAdminId, actor.getId(), day, prompt, completion, total);
				log.info(
						"Recorded usage after retry owner={} user={} day={} total={}",
						ownerAdminId,
						actor.getId(),
						day,
						total
				);
			} catch (Exception retryEx) {
				log.error(
						"Failed to record usage owner={} user={} day={}: {}",
						ownerAdminId,
						actor.getId(),
						day,
						retryEx.getMessage(),
						retryEx
				);
			}
		}
	}

	private void upsertUsage(
			String ownerAdminId,
			String userId,
			String day,
			long prompt,
			long completion,
			long total
	) {
		UsageDaily row = usageDailyRepository
				.findByOwnerAdminIdAndUserIdAndDay(ownerAdminId, userId, day)
				.orElseGet(() -> UsageDaily.builder()
						.ownerAdminId(ownerAdminId)
						.userId(userId)
						.day(day)
						.promptTokens(0)
						.completionTokens(0)
						.totalTokens(0)
						.requestCount(0)
						.build());

		row.setPromptTokens(row.getPromptTokens() + prompt);
		row.setCompletionTokens(row.getCompletionTokens() + completion);
		row.setTotalTokens(row.getTotalTokens() + total);
		row.setRequestCount(row.getRequestCount() + 1);
		row.setUpdatedAt(Instant.now());

		try {
			usageDailyRepository.save(row);
		} catch (DuplicateKeyException ex) {
			UsageDaily existing = usageDailyRepository
					.findByOwnerAdminIdAndUserIdAndDay(ownerAdminId, userId, day)
					.orElseThrow(() -> ex);
			existing.setPromptTokens(existing.getPromptTokens() + prompt);
			existing.setCompletionTokens(existing.getCompletionTokens() + completion);
			existing.setTotalTokens(existing.getTotalTokens() + total);
			existing.setRequestCount(existing.getRequestCount() + 1);
			existing.setUpdatedAt(Instant.now());
			usageDailyRepository.save(existing);
		}
	}

	/**
	 * Rough token estimate when providers don't return usage metadata.
	 * Heuristic: ceil(characterCount / 4) — common English/code approximation.
	 */
	public static long estimateTokens(String text) {
		if (text == null || text.isBlank()) {
			return 0;
		}
		return Math.max(1, (text.length() + 3) / 4);
	}

	public UsageSummaryResponse workspaceUsage(User admin) {
		if (admin == null || !admin.isAdmin()) {
			throw new ForbiddenException("Only admins can view token usage");
		}

		LocalDate today = LocalDate.now(ZoneId.systemDefault());
		String todayKey = today.format(DAY);
		String monthStart = today.withDayOfMonth(1).format(DAY);
		String monthEnd = today.format(DAY);

		List<UsageDaily> rows = usageDailyRepository
				.findByOwnerAdminIdAndDayBetweenOrderByDayAsc(admin.getId(), monthStart, monthEnd);

		Map<String, Acc> byUser = new HashMap<>();
		long todayTokens = 0;
		long monthTokens = 0;
		long todayRequests = 0;
		long monthRequests = 0;

		for (UsageDaily row : rows) {
			Acc acc = byUser.computeIfAbsent(row.getUserId(), ignored -> new Acc());
			acc.monthTokens += row.getTotalTokens();
			acc.monthRequests += row.getRequestCount();
			acc.monthPrompt += row.getPromptTokens();
			acc.monthCompletion += row.getCompletionTokens();
			monthTokens += row.getTotalTokens();
			monthRequests += row.getRequestCount();

			if (todayKey.equals(row.getDay())) {
				acc.todayTokens += row.getTotalTokens();
				acc.todayRequests += row.getRequestCount();
				acc.todayPrompt += row.getPromptTokens();
				acc.todayCompletion += row.getCompletionTokens();
				todayTokens += row.getTotalTokens();
				todayRequests += row.getRequestCount();
			}
		}

		List<User> people = new ArrayList<>();
		people.add(admin);
		people.addAll(userRepository.findByOwnerAdminIdOrderByCreatedAtDesc(admin.getId()));

		List<UsageSummaryResponse.UsageUserRow> userRows = new ArrayList<>();
		for (User person : people) {
			Acc acc = byUser.getOrDefault(person.getId(), new Acc());
			userRows.add(UsageSummaryResponse.UsageUserRow.builder()
					.userId(person.getId())
					.fullName(person.getFullName())
					.email(person.getEmail())
					.role(person.isAdmin() ? User.ROLE_ADMIN : User.ROLE_USER)
					.todayTokens(acc.todayTokens)
					.monthTokens(acc.monthTokens)
					.todayRequests(acc.todayRequests)
					.monthRequests(acc.monthRequests)
					.todayPromptTokens(acc.todayPrompt)
					.todayCompletionTokens(acc.todayCompletion)
					.monthPromptTokens(acc.monthPrompt)
					.monthCompletionTokens(acc.monthCompletion)
					.build());
		}

		userRows.sort((a, b) -> Long.compare(b.getMonthTokens(), a.getMonthTokens()));

		return UsageSummaryResponse.builder()
				.today(todayKey)
				.month(today.format(DateTimeFormatter.ofPattern("yyyy-MM")))
				.todayTokens(todayTokens)
				.monthTokens(monthTokens)
				.todayRequests(todayRequests)
				.monthRequests(monthRequests)
				.users(userRows)
				.build();
	}

	private static final class Acc {
		long todayTokens;
		long monthTokens;
		long todayRequests;
		long monthRequests;
		long todayPrompt;
		long todayCompletion;
		long monthPrompt;
		long monthCompletion;
	}
}
