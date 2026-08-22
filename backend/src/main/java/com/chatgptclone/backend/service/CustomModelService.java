package com.chatgptclone.backend.service;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import com.chatgptclone.backend.dto.CustomModelRequest;
import com.chatgptclone.backend.dto.CustomModelResponse;
import com.chatgptclone.backend.exception.BadRequestException;
import com.chatgptclone.backend.exception.ConflictException;
import com.chatgptclone.backend.exception.NotFoundException;
import com.chatgptclone.backend.model.CustomModel;
import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.repository.CustomModelRepository;

@Service
public class CustomModelService {

	private final CustomModelRepository customModelRepository;
	private final AdminUserService adminUserService;
	private final SecretCryptoService secretCryptoService;
	private final SsrfGuardService ssrfGuardService;

	public CustomModelService(
			CustomModelRepository customModelRepository,
			AdminUserService adminUserService,
			SecretCryptoService secretCryptoService,
			SsrfGuardService ssrfGuardService
	) {
		this.customModelRepository = customModelRepository;
		this.adminUserService = adminUserService;
		this.secretCryptoService = secretCryptoService;
		this.ssrfGuardService = ssrfGuardService;
	}

	public List<CustomModelResponse> list(User user) {
		if (user.isAdmin()) {
			return customModelRepository.findByUserIdOrderByCreatedAtDesc(user.getId()).stream()
					.map(this::toResponse)
					.toList();
		}

		String ownerAdminId = user.getOwnerAdminId();
		if (ownerAdminId == null || ownerAdminId.isBlank()) {
			return List.of();
		}

		List<String> allowedIds = user.effectiveAllowedCustomModelIds();
		List<CustomModel> adminModels =
				customModelRepository.findByUserIdOrderByCreatedAtDesc(ownerAdminId);

		// If allow-list is empty but user belongs to an admin, expose all of that admin's
		// providers so invite/manual users can chat without a stuck empty picker.
		if (allowedIds.isEmpty()) {
			return adminModels.stream().map(this::toResponse).toList();
		}

		Map<String, CustomModel> byId = adminModels.stream()
				.filter(model -> allowedIds.contains(model.getId()))
				.collect(Collectors.toMap(CustomModel::getId, Function.identity(), (a, b) -> a));

		return allowedIds.stream()
				.map(byId::get)
				.filter(model -> model != null)
				.sorted(Comparator.comparing(
						CustomModel::getCreatedAt,
						Comparator.nullsLast(Comparator.reverseOrder())
				))
				.map(this::toResponse)
				.toList();
	}

	public CustomModelResponse create(User user, CustomModelRequest request) {
		requireAdminManager(user);

		String name = normalizeName(request.getName());
		String baseUrl = normalizeBaseUrl(request.getBaseUrl());
		String apiKey = normalizeApiKey(request.getApiKey());

		if (customModelRepository.existsByUserIdAndBaseUrlIgnoreCase(user.getId(), baseUrl)) {
			throw new ConflictException("A model with this API URL already exists");
		}

		CustomModel model = CustomModel.builder()
				.userId(user.getId())
				.name(name)
				.baseUrl(baseUrl)
				.apiKey(apiKey == null ? null : secretCryptoService.encrypt(apiKey))
				.build();

		try {
			return toResponse(customModelRepository.save(model));
		} catch (DuplicateKeyException ex) {
			throw new ConflictException("A model with this API URL already exists");
		}
	}

	public CustomModelResponse update(User user, String id, CustomModelRequest request) {
		requireAdminManager(user);

		CustomModel model = customModelRepository.findByIdAndUserId(id, user.getId())
				.orElseThrow(() -> new NotFoundException("Custom model not found"));

		String name = normalizeName(request.getName());
		String baseUrl = normalizeBaseUrl(request.getBaseUrl());
		String apiKey = normalizeApiKey(request.getApiKey());

		if (customModelRepository.existsByUserIdAndBaseUrlIgnoreCaseAndIdNot(user.getId(), baseUrl, id)) {
			throw new ConflictException("A model with this API URL already exists");
		}

		model.setName(name);
		model.setBaseUrl(baseUrl);
		// Blank apiKey on update keeps the existing key; non-blank replaces (encrypted).
		if (apiKey != null) {
			model.setApiKey(secretCryptoService.encrypt(apiKey));
		} else if (model.getApiKey() != null && !secretCryptoService.isEncrypted(model.getApiKey())) {
			// Lazily migrate legacy plaintext keys on any settings save.
			model.setApiKey(secretCryptoService.encrypt(model.getApiKey()));
		}

		try {
			return toResponse(customModelRepository.save(model));
		} catch (DuplicateKeyException ex) {
			throw new ConflictException("A model with this API URL already exists");
		}
	}

	public void delete(User user, String id) {
		requireAdminManager(user);

		CustomModel model = customModelRepository.findByIdAndUserId(id, user.getId())
				.orElseThrow(() -> new NotFoundException("Custom model not found"));
		customModelRepository.delete(model);
		adminUserService.pruneAllowedModelId(user.getId(), id);
	}

	private void requireAdminManager(User user) {
		if (!user.isAdmin()) {
			throw new BadRequestException("Only admins can manage model providers");
		}
	}

	private String normalizeName(String name) {
		return name.trim().replaceAll("\\s+", " ");
	}

	private String normalizeApiKey(String apiKey) {
		if (apiKey == null) {
			return null;
		}
		String trimmed = apiKey.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}

	private String normalizeBaseUrl(String rawUrl) {
		return ssrfGuardService.validateAndNormalizeBaseUrl(rawUrl);
	}

	private CustomModelResponse toResponse(CustomModel model) {
		return CustomModelResponse.builder()
				.id(model.getId())
				.name(model.getName())
				.baseUrl(model.getBaseUrl())
				.hasApiKey(model.getApiKey() != null && !model.getApiKey().isBlank())
				.createdAt(model.getCreatedAt())
				.updatedAt(model.getUpdatedAt())
				.build();
	}
}
