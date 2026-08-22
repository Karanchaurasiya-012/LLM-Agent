package com.chatgptclone.backend.service;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Service;

import com.chatgptclone.backend.config.RateLimitProperties;
import com.chatgptclone.backend.exception.RateLimitExceededException;

@Service
public class RateLimitService {

	private static final long WINDOW_MS = 60_000L;

	private final RateLimitProperties properties;
	private final Map<String, Deque<Long>> buckets = new ConcurrentHashMap<>();

	public RateLimitService(RateLimitProperties properties) {
		this.properties = properties;
	}

	public void checkAuth(String clientKey) {
		check("auth:" + clientKey, properties.getAuthPerMinute(), "Too many login/signup attempts. Please wait a minute and try again.");
	}

	public void checkChat(String clientKey) {
		check("chat:" + clientKey, properties.getChatPerMinute(), "Too many chat requests. Please wait a minute and try again.");
	}

	private void check(String key, int limit, String message) {
		long now = System.currentTimeMillis();
		Deque<Long> timestamps = buckets.computeIfAbsent(key, ignored -> new ArrayDeque<>());
		synchronized (timestamps) {
			while (!timestamps.isEmpty() && now - timestamps.peekFirst() >= WINDOW_MS) {
				timestamps.pollFirst();
			}
			if (timestamps.size() >= limit) {
				throw new RateLimitExceededException(message);
			}
			timestamps.addLast(now);
		}

		// Light cleanup to avoid unbounded map growth
		if (buckets.size() > 10_000) {
			purgeStale(now);
		}
	}

	private void purgeStale(long now) {
		Iterator<Map.Entry<String, Deque<Long>>> it = buckets.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<String, Deque<Long>> entry = it.next();
			Deque<Long> q = entry.getValue();
			synchronized (q) {
				while (!q.isEmpty() && now - q.peekFirst() >= WINDOW_MS) {
					q.pollFirst();
				}
				if (q.isEmpty()) {
					it.remove();
				}
			}
		}
	}
}
