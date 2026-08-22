package com.chatgptclone.backend.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.chatgptclone.backend.config.RagProperties;
import com.chatgptclone.backend.model.CustomModel;
import com.chatgptclone.backend.model.DocumentChunk;
import com.chatgptclone.backend.model.UploadedFile;
import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.repository.CustomModelRepository;
import com.chatgptclone.backend.repository.DocumentChunkRepository;

@Service
public class RagService {

	private static final Logger log = LoggerFactory.getLogger(RagService.class);
	private static final Pattern TOKEN_SPLIT = Pattern.compile("[^a-z0-9]+");

	private final RagProperties ragProperties;
	private final DocumentChunkRepository chunkRepository;
	private final FileStorageService fileStorageService;
	private final LlmProxyService llmProxyService;
	private final CustomModelRepository customModelRepository;

	public RagService(
			RagProperties ragProperties,
			DocumentChunkRepository chunkRepository,
			FileStorageService fileStorageService,
			LlmProxyService llmProxyService,
			CustomModelRepository customModelRepository
	) {
		this.ragProperties = ragProperties;
		this.chunkRepository = chunkRepository;
		this.fileStorageService = fileStorageService;
		this.llmProxyService = llmProxyService;
		this.customModelRepository = customModelRepository;
	}

	/**
	 * Index one project file: extract → chunk → optional embed → save.
	 */
	public void ingestFile(User user, UploadedFile file) {
		if (!ragProperties.isEnabled() || user == null || file == null || file.getProjectId() == null) {
			return;
		}
		try {
			chunkRepository.deleteByFileIdAndUserId(file.getId(), user.getId());

			String text = fileStorageService.extractFileText(file);
			if (text == null || text.isBlank()) {
				log.info("RAG skip (no text): file={} project={}", file.getOriginalName(), file.getProjectId());
				return;
			}

			List<String> parts = chunkText(text);
			if (parts.isEmpty()) {
				return;
			}

			CustomModel embedModel = resolveEmbeddingProvider(user);
			String embeddingModelName = resolveEmbeddingModelName(embedModel);
			List<DocumentChunk> chunks = new ArrayList<>();
			int index = 0;
			for (String part : parts) {
				if (index >= ragProperties.getMaxChunksPerFile()) {
					break;
				}
				List<Double> embedding = List.of();
				if (embedModel != null && embeddingModelName != null) {
					embedding = llmProxyService.createEmbedding(embedModel, embeddingModelName, part);
				}
				chunks.add(DocumentChunk.builder()
						.userId(user.getId())
						.projectId(file.getProjectId())
						.fileId(file.getId())
						.fileName(file.getOriginalName())
						.chunkIndex(index++)
						.text(part)
						.embedding(embedding == null ? List.of() : embedding)
						.embeddingModel(embedding == null || embedding.isEmpty() ? null : embeddingModelName)
						.build());
			}
			chunkRepository.saveAll(chunks);
			log.info(
					"RAG indexed file={} chunks={} embeddings={} project={}",
					file.getOriginalName(),
					chunks.size(),
					chunks.stream().filter(c -> c.getEmbedding() != null && !c.getEmbedding().isEmpty()).count(),
					file.getProjectId()
			);
		} catch (Exception ex) {
			log.warn("RAG ingest failed for file {}: {}", file.getId(), ex.getMessage());
		}
	}

	public void ingestFiles(User user, List<UploadedFile> files) {
		if (files == null) {
			return;
		}
		for (UploadedFile file : files) {
			ingestFile(user, file);
		}
	}

	public void deleteFileIndex(User user, String fileId) {
		if (user == null || fileId == null) {
			return;
		}
		chunkRepository.deleteByFileIdAndUserId(fileId, user.getId());
	}

	public void deleteProjectIndex(User user, String projectId) {
		if (user == null || projectId == null) {
			return;
		}
		chunkRepository.deleteByProjectIdAndUserId(projectId, user.getId());
	}

	/**
	 * Build project context for chat: real RAG retrieve, with safe fallbacks.
	 */
	public String buildProjectRagContext(User user, String projectId, String query, CustomModel chatModel) {
		if (projectId == null || projectId.isBlank() || user == null) {
			return null;
		}

		List<UploadedFile> files = fileStorageService.listProjectFiles(user, projectId);
		if (files.isEmpty()) {
			return null;
		}

		if (!ragProperties.isEnabled()) {
			String legacy = fileStorageService.buildProjectContext(files);
			return legacy == null || legacy.isBlank() ? null : legacy;
		}

		ensureProjectIndexed(user, files);

		List<DocumentChunk> chunks = chunkRepository.findByProjectIdAndUserId(projectId, user.getId());
		if (chunks.isEmpty()) {
			// Binary-only project or extract failed — keep legacy metadata brief.
			String legacy = fileStorageService.buildProjectContext(files);
			return legacy == null || legacy.isBlank() ? null : legacy;
		}

		int totalChars = chunks.stream().mapToInt(c -> c.getText() == null ? 0 : c.getText().length()).sum();
		if (totalChars <= ragProperties.getFullInjectMaxChars()) {
			return buildFullChunkContext(chunks, "small project — full text");
		}

		String q = query == null ? "" : query.trim();
		List<ScoredChunk> ranked = rankChunks(user, chunks, q, chatModel);
		if (ranked.isEmpty()) {
			return buildFullChunkContext(
					chunks.stream().limit(ragProperties.getTopK()).toList(),
					"fallback sample"
			);
		}

		return buildRetrievedContext(ranked);
	}

	private void ensureProjectIndexed(User user, List<UploadedFile> files) {
		for (UploadedFile file : files) {
			long count = chunkRepository.countByFileIdAndUserId(file.getId(), user.getId());
			if (count == 0) {
				ingestFile(user, file);
			}
		}
	}

	private List<ScoredChunk> rankChunks(
			User user,
			List<DocumentChunk> chunks,
			String query,
			CustomModel chatModel
	) {
		int topK = Math.max(1, ragProperties.getTopK());
		if (query.isBlank()) {
			return chunks.stream()
					.limit(topK)
					.map(c -> new ScoredChunk(c, 0))
					.toList();
		}

		CustomModel embedProvider = chatModel != null ? chatModel : resolveEmbeddingProvider(user);
		String embeddingModelName = resolveEmbeddingModelName(embedProvider);
		List<Double> queryEmbedding = List.of();
		if (embedProvider != null && embeddingModelName != null) {
			queryEmbedding = llmProxyService.createEmbedding(embedProvider, embeddingModelName, query);
		}

		boolean useVector = queryEmbedding != null
				&& !queryEmbedding.isEmpty()
				&& chunks.stream().anyMatch(c -> c.getEmbedding() != null && !c.getEmbedding().isEmpty());

		List<ScoredChunk> scored = new ArrayList<>();
		if (useVector) {
			for (DocumentChunk chunk : chunks) {
				if (chunk.getEmbedding() == null || chunk.getEmbedding().isEmpty()) {
					continue;
				}
				double score = cosine(queryEmbedding, chunk.getEmbedding());
				if (score > 0.05) {
					scored.add(new ScoredChunk(chunk, score));
				}
			}
		}

		if (scored.isEmpty()) {
			// Keyword / lexical RAG — works even without embedding APIs (e.g. plain Ollama chat).
			Set<String> queryTokens = tokenize(query);
			for (DocumentChunk chunk : chunks) {
				double score = lexicalScore(queryTokens, chunk.getText());
				if (score > 0) {
					scored.add(new ScoredChunk(chunk, score));
				}
			}
		}

		scored.sort(Comparator.comparingDouble(ScoredChunk::score).reversed());
		if (scored.isEmpty()) {
			return chunks.stream().limit(topK).map(c -> new ScoredChunk(c, 0)).toList();
		}
		return scored.stream().limit(topK).toList();
	}

	private String buildRetrievedContext(List<ScoredChunk> ranked) {
		StringBuilder out = new StringBuilder();
		out.append("The user is working inside a project. The following excerpts were retrieved ")
				.append("because they are most relevant to the user's question (RAG). ")
				.append("Prefer these sources. Cite file names when helpful.\n");

		int budget = ragProperties.getMaxContextChars();
		Set<String> seen = new HashSet<>();
		for (ScoredChunk item : ranked) {
			DocumentChunk chunk = item.chunk();
			String key = chunk.getFileId() + "#" + chunk.getChunkIndex();
			if (!seen.add(key)) {
				continue;
			}
			String block = "\n--- Source: " + chunk.getFileName()
					+ " (chunk " + (chunk.getChunkIndex() + 1) + ") ---\n"
					+ chunk.getText() + "\n";
			if (block.length() > budget) {
				out.append(block, 0, budget).append("\n…(truncated)\n");
				break;
			}
			out.append(block);
			budget -= block.length();
			if (budget <= 0) {
				break;
			}
		}
		return out.toString().trim();
	}

	private String buildFullChunkContext(List<DocumentChunk> chunks, String reason) {
		StringBuilder out = new StringBuilder();
		out.append("The user is working inside a project. Use these project files as primary context")
				.append(" (").append(reason).append(").\n");
		int budget = ragProperties.getMaxContextChars();
		Map<String, Boolean> headerOnce = new LinkedHashMap<>();
		for (DocumentChunk chunk : chunks) {
			if (!headerOnce.containsKey(chunk.getFileId())) {
				headerOnce.put(chunk.getFileId(), true);
				String header = "\n--- File: " + chunk.getFileName() + " ---\n";
				if (header.length() > budget) {
					break;
				}
				out.append(header);
				budget -= header.length();
			}
			String text = chunk.getText() == null ? "" : chunk.getText();
			if (text.length() + 1 > budget) {
				out.append(text, 0, Math.max(0, budget)).append("\n…(truncated)\n");
				break;
			}
			out.append(text).append('\n');
			budget -= text.length() + 1;
			if (budget <= 0) {
				break;
			}
		}
		return out.toString().trim();
	}

	List<String> chunkText(String text) {
		String normalized = text.replace("\r\n", "\n").replace('\r', '\n').trim();
		if (normalized.isEmpty()) {
			return List.of();
		}
		int size = Math.max(200, ragProperties.getChunkSize());
		int overlap = Math.min(Math.max(0, ragProperties.getChunkOverlap()), size / 2);

		List<String> chunks = new ArrayList<>();
		int start = 0;
		while (start < normalized.length()) {
			int end = Math.min(normalized.length(), start + size);
			if (end < normalized.length()) {
				int breakAt = normalized.lastIndexOf('\n', end);
				if (breakAt > start + size / 3) {
					end = breakAt;
				}
			}
			String piece = normalized.substring(start, end).trim();
			if (!piece.isEmpty()) {
				chunks.add(piece);
			}
			if (end >= normalized.length()) {
				break;
			}
			start = Math.max(end - overlap, start + 1);
		}
		return chunks;
	}

	private CustomModel resolveEmbeddingProvider(User user) {
		if (user == null) {
			return null;
		}
		if (user.isAdmin()) {
			List<CustomModel> owned = customModelRepository.findByUserIdOrderByCreatedAtDesc(user.getId());
			return owned.isEmpty() ? null : owned.get(0);
		}
		String owner = user.getOwnerAdminId();
		if (owner == null || owner.isBlank()) {
			return null;
		}
		List<CustomModel> owned = customModelRepository.findByUserIdOrderByCreatedAtDesc(owner);
		List<String> allowed = user.effectiveAllowedCustomModelIds();
		if (allowed.isEmpty()) {
			return owned.isEmpty() ? null : owned.get(0);
		}
		return owned.stream().filter(m -> allowed.contains(m.getId())).findFirst().orElse(null);
	}

	private String resolveEmbeddingModelName(CustomModel model) {
		if (model == null) {
			return null;
		}
		String configured = ragProperties.getEmbeddingModel();
		if (configured != null && !configured.isBlank()) {
			return configured.trim();
		}
		String base = model.getBaseUrl() == null ? "" : model.getBaseUrl().toLowerCase(Locale.ROOT);
		if (base.contains("11434") || base.contains("ollama")) {
			return "nomic-embed-text";
		}
		if (base.contains("openrouter.ai")) {
			return "openai/text-embedding-3-small";
		}
		if (base.contains("googleapis.com") || base.contains("gemini")) {
			return "text-embedding-004";
		}
		return "text-embedding-3-small";
	}

	private static Set<String> tokenize(String text) {
		String[] parts = TOKEN_SPLIT.split(text.toLowerCase(Locale.ROOT));
		Set<String> tokens = new HashSet<>();
		for (String part : parts) {
			if (part.length() >= 2) {
				tokens.add(part);
			}
		}
		return tokens;
	}

	private static double lexicalScore(Set<String> queryTokens, String text) {
		if (queryTokens.isEmpty() || text == null || text.isBlank()) {
			return 0;
		}
		Set<String> docTokens = tokenize(text);
		if (docTokens.isEmpty()) {
			return 0;
		}
		int hits = 0;
		for (String token : queryTokens) {
			if (docTokens.contains(token)) {
				hits++;
			}
		}
		if (hits == 0) {
			// substring boost for short proper nouns / filenames
			String lower = text.toLowerCase(Locale.ROOT);
			for (String token : queryTokens) {
				if (token.length() >= 3 && lower.contains(token)) {
					hits++;
				}
			}
		}
		return hits / (double) queryTokens.size();
	}

	private static double cosine(List<Double> a, List<Double> b) {
		int n = Math.min(a.size(), b.size());
		if (n == 0) {
			return 0;
		}
		double dot = 0;
		double na = 0;
		double nb = 0;
		for (int i = 0; i < n; i++) {
			double x = a.get(i);
			double y = b.get(i);
			dot += x * y;
			na += x * x;
			nb += y * y;
		}
		if (na == 0 || nb == 0) {
			return 0;
		}
		return dot / (Math.sqrt(na) * Math.sqrt(nb));
	}

	private record ScoredChunk(DocumentChunk chunk, double score) {
	}
}
