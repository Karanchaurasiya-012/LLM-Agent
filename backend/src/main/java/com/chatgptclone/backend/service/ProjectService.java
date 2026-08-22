package com.chatgptclone.backend.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.chatgptclone.backend.dto.FileResponse;
import com.chatgptclone.backend.dto.ProjectRequest;
import com.chatgptclone.backend.dto.ProjectResponse;
import com.chatgptclone.backend.exception.NotFoundException;
import com.chatgptclone.backend.model.Conversation;
import com.chatgptclone.backend.model.Project;
import com.chatgptclone.backend.model.User;
import com.chatgptclone.backend.repository.ChatMessageRepository;
import com.chatgptclone.backend.repository.ConversationRepository;
import com.chatgptclone.backend.repository.ProjectRepository;
import com.chatgptclone.backend.repository.UploadedFileRepository;

@Service
public class ProjectService {

	public static final String LIBRARY_PROJECT_NAME = "__library__";

	private final ProjectRepository projectRepository;
	private final UploadedFileRepository uploadedFileRepository;
	private final ConversationRepository conversationRepository;
	private final ChatMessageRepository chatMessageRepository;
	private final FileStorageService fileStorageService;
	private final RagService ragService;

	public ProjectService(
			ProjectRepository projectRepository,
			UploadedFileRepository uploadedFileRepository,
			ConversationRepository conversationRepository,
			ChatMessageRepository chatMessageRepository,
			FileStorageService fileStorageService,
			RagService ragService
	) {
		this.projectRepository = projectRepository;
		this.uploadedFileRepository = uploadedFileRepository;
		this.conversationRepository = conversationRepository;
		this.chatMessageRepository = chatMessageRepository;
		this.fileStorageService = fileStorageService;
		this.ragService = ragService;
	}

	public List<ProjectResponse> list(User user) {
		return projectRepository.findByUserIdOrderByUpdatedAtDesc(user.getId()).stream()
				.filter(project -> !LIBRARY_PROJECT_NAME.equalsIgnoreCase(project.getName()))
				.map(project -> toResponse(user, project, false))
				.toList();
	}

	public ProjectResponse get(User user, String id) {
		return toResponse(user, requireOwned(user, id), true);
	}

	public ProjectResponse create(User user, ProjectRequest request) {
		String name = request.getName().trim().replaceAll("\\s+", " ");
		String description = request.getDescription() == null
				? null
				: request.getDescription().trim();
		if (description != null && description.isBlank()) {
			description = null;
		}

		Project project = projectRepository.save(Project.builder()
				.userId(user.getId())
				.name(name)
				.description(description)
				.build());
		return toResponse(user, project, true);
	}

	public ProjectResponse update(User user, String id, ProjectRequest request) {
		Project project = requireOwned(user, id);
		if (request.getName() != null && !request.getName().isBlank()) {
			project.setName(request.getName().trim().replaceAll("\\s+", " "));
		}
		if (request.getDescription() != null) {
			String description = request.getDescription().trim();
			project.setDescription(description.isBlank() ? null : description);
		}
		return toResponse(user, projectRepository.save(project), true);
	}

	public void delete(User user, String id) {
		Project project = requireOwned(user, id);

		List<Conversation> conversations = conversationRepository
				.findByUserIdAndProjectIdOrderByUpdatedAtDesc(user.getId(), id);
		for (Conversation conversation : conversations) {
			chatMessageRepository.deleteByConversationIdAndUserId(conversation.getId(), user.getId());
		}
		conversationRepository.deleteAll(conversations);
		ragService.deleteProjectIndex(user, id);
		fileStorageService.deleteProjectFiles(user, id);
		projectRepository.delete(project);
	}

	public List<FileResponse> listFiles(User user, String projectId) {
		requireOwned(user, projectId);
		return fileStorageService.listProjectFileResponses(user, projectId);
	}

	public List<FileResponse> uploadFiles(User user, String projectId, MultipartFile[] files) {
		requireOwned(user, projectId);
		List<FileResponse> saved = fileStorageService.storeAll(user, files, projectId);
		// Touch project updatedAt
		Project project = requireOwned(user, projectId);
		projectRepository.save(project);
		// RAG index (chunk + embed/keyword) so Trial-style projects can retrieve on chat.
		for (FileResponse file : saved) {
			uploadedFileRepository.findByIdAndUserId(file.getId(), user.getId())
					.ifPresent(uploaded -> ragService.ingestFile(user, uploaded));
		}
		return saved;
	}

	public void deleteFile(User user, String projectId, String fileId) {
		requireOwned(user, projectId);
		uploadedFileRepository.findByIdAndUserIdAndProjectId(fileId, user.getId(), projectId)
				.orElseThrow(() -> new NotFoundException("File not found in this project"));
		ragService.deleteFileIndex(user, fileId);
		fileStorageService.deleteOwnedFile(user, fileId);
	}

	public List<FileResponse> listLibraryFiles(User user) {
		Project library = requireLibrary(user);
		return fileStorageService.listProjectFileResponses(user, library.getId());
	}

	public List<FileResponse> uploadLibraryFiles(User user, MultipartFile[] files) {
		Project library = requireLibrary(user);
		List<FileResponse> saved = fileStorageService.storeAll(user, files, library.getId());
		projectRepository.save(library);
		return saved;
	}

	public void deleteLibraryFile(User user, String fileId) {
		Project library = requireLibrary(user);
		deleteFile(user, library.getId(), fileId);
	}

	private Project requireLibrary(User user) {
		return projectRepository.findByUserIdAndNameIgnoreCase(user.getId(), LIBRARY_PROJECT_NAME)
				.orElseGet(() -> projectRepository.save(Project.builder()
						.userId(user.getId())
						.name(LIBRARY_PROJECT_NAME)
						.description("Personal project files")
						.build()));
	}

	public Project requireOwned(User user, String id) {
		return projectRepository.findByIdAndUserId(id, user.getId())
				.orElseThrow(() -> new NotFoundException("Project not found"));
	}

	private ProjectResponse toResponse(User user, Project project, boolean includeFiles) {
		List<FileResponse> files = includeFiles
				? fileStorageService.listProjectFileResponses(user, project.getId())
				: List.of();
		long count = includeFiles
				? files.size()
				: uploadedFileRepository.countByUserIdAndProjectId(user.getId(), project.getId());

		return ProjectResponse.builder()
				.id(project.getId())
				.name(project.getName())
				.description(project.getDescription())
				.createdAt(project.getCreatedAt())
				.updatedAt(project.getUpdatedAt())
				.fileCount((int) count)
				.files(files)
				.build();
	}
}
