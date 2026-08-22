"use client";

import { FormEvent, useEffect, useRef, useState } from "react";

import { FilePreviewModal } from "@/components/chat/FilePreviewModal";
import type { Project, ProjectFile } from "@/types/project";

type ProjectsSectionProps = {
  projects: Project[];
  expandedProjectId: string | null;
  chatProjectId: string | null;
  files: ProjectFile[];
  uploading: boolean;
  error?: string;
  onCreateProject: (name: string) => void | Promise<void>;
  onToggleExpand: (id: string) => void;
  onOpenProjectChat: (id: string) => void;
  onDeleteProject: (id: string) => void | Promise<void>;
  onUploadFiles: (files: File[]) => void | Promise<void>;
  onDeleteFile: (fileId: string) => void | Promise<void>;
};

export function ProjectsSection({
  projects,
  expandedProjectId,
  chatProjectId,
  files,
  uploading,
  error,
  onCreateProject,
  onToggleExpand,
  onOpenProjectChat,
  onDeleteProject,
  onUploadFiles,
  onDeleteFile,
}: ProjectsSectionProps) {
  const [sectionOpen, setSectionOpen] = useState(false);
  const [creating, setCreating] = useState(false);
  const [name, setName] = useState("");
  const [busy, setBusy] = useState(false);
  const [localError, setLocalError] = useState("");
  const [previewFile, setPreviewFile] = useState<ProjectFile | null>(null);
  const inputRef = useRef<HTMLInputElement>(null);
  const fileRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (!creating) return;
    const t = window.setTimeout(() => inputRef.current?.focus(), 30);
    return () => window.clearTimeout(t);
  }, [creating]);

  async function submitCreate(event: FormEvent) {
    event.preventDefault();
    const trimmed = name.trim();
    if (!trimmed || busy) return;
    setBusy(true);
    setLocalError("");
    try {
      await onCreateProject(trimmed);
      setName("");
      setCreating(false);
      setSectionOpen(true);
    } catch (err) {
      setLocalError(err instanceof Error ? err.message : "Could not create project");
    } finally {
      setBusy(false);
    }
  }

  function cancelCreate() {
    setCreating(false);
    setName("");
    setLocalError("");
  }

  function startCreate() {
    setSectionOpen(true);
    setCreating(true);
    setLocalError("");
    setName("");
  }

  return (
    <section className={`projects-section ${sectionOpen ? "is-open" : ""}`} aria-label="Projects">
      <div className="projects-section-head">
        <button
          type="button"
          className="projects-section-toggle"
          aria-expanded={sectionOpen}
          onClick={() => setSectionOpen((open) => !open)}
        >
          <ChevronIcon open={sectionOpen} />
          <FolderIcon />
          <span>Projects</span>
          {projects.length > 0 ? (
            <em className="projects-section-count">{projects.length}</em>
          ) : null}
        </button>
        <button
          type="button"
          className="projects-tool-btn"
          aria-label="New project"
          title="New project"
          onClick={startCreate}
        >
          <PlusSmallIcon />
        </button>
      </div>

      {sectionOpen ? (
        <div className="projects-section-body">
          {creating ? (
            <form
              className="project-folder-create"
              onSubmit={(e) => void submitCreate(e)}
              onKeyDown={(e) => {
                if (e.key === "Escape") {
                  e.preventDefault();
                  cancelCreate();
                }
              }}
            >
              <label className="project-folder-create-label" htmlFor="project-name-input">
                New folder
              </label>
              <input
                id="project-name-input"
                ref={inputRef}
                value={name}
                onChange={(e) => setName(e.target.value)}
                placeholder="Project name"
                maxLength={80}
                disabled={busy}
                required
                autoComplete="off"
              />
              {(localError || error) && creating ? (
                <p className="project-create-error" role="alert">
                  {localError || error}
                </p>
              ) : null}
              <div className="project-folder-create-actions">
                <button type="button" className="btn-ghost-sm" disabled={busy} onClick={cancelCreate}>
                  Cancel
                </button>
                <button type="submit" className="btn-primary-sm" disabled={busy || !name.trim()}>
                  {busy ? "Creating…" : "Create"}
                </button>
              </div>
            </form>
          ) : null}

          {!creating && (localError || error) ? (
            <p className="project-create-error" role="alert">
              {localError || error}
            </p>
          ) : null}

          {projects.length > 0 ? (
            <ul className="projects-list">
              {projects.map((project) => {
                const expanded = project.id === expandedProjectId;
                const chatting = project.id === chatProjectId;
                const count = expanded ? files.length : project.fileCount ?? 0;
                return (
                  <li
                    key={project.id}
                    className={`project-folder ${expanded ? "is-expanded" : ""} ${
                      chatting ? "is-chatting" : ""
                    }`}
                  >
                    <div className="project-folder-row">
                      <button
                        type="button"
                        className="project-folder-chevron-btn"
                        aria-label={expanded ? "Hide files" : "Show files"}
                        aria-expanded={expanded}
                        onClick={() => onToggleExpand(project.id)}
                      >
                        <ChevronIcon open={expanded} />
                      </button>
                      <button
                        type="button"
                        className="project-folder-open"
                        onClick={() => onOpenProjectChat(project.id)}
                        title={project.name}
                      >
                        <FolderIcon />
                        <span className="project-folder-name">{project.name}</span>
                        {count > 0 ? (
                          <em className="project-folder-count">{count}</em>
                        ) : null}
                      </button>
                      <button
                        type="button"
                        className="project-folder-delete"
                        aria-label={`Delete ${project.name}`}
                        onClick={() => void onDeleteProject(project.id)}
                      >
                        <TrashIcon />
                      </button>
                    </div>

                    {expanded ? (
                      <div className="project-folder-body">
                        <div className="project-folder-tools">
                          <span className="project-folder-files-label">
                            {uploading
                              ? "Uploading…"
                              : `${files.length} file${files.length === 1 ? "" : "s"}`}
                          </span>
                          <button
                            type="button"
                            className="project-add-files-btn"
                            disabled={uploading}
                            onClick={() => fileRef.current?.click()}
                          >
                            + Add files
                          </button>
                        </div>
                        <input
                          ref={fileRef}
                          type="file"
                          multiple
                          accept="image/*,video/*,audio/*,.pdf,.txt,.md,.doc,.docx,.csv,.json,.xml,.html,.zip"
                          hidden
                          onChange={(e) => {
                            const list = e.target.files;
                            if (list?.length) void onUploadFiles(Array.from(list));
                            e.target.value = "";
                          }}
                        />
                        {files.length === 0 && !uploading ? (
                          <p className="project-files-hint">No files yet</p>
                        ) : (
                          <ul className="projects-file-list">
                            {files.map((file) => (
                              <li key={file.id} className="projects-file-row">
                                <button
                                  type="button"
                                  className="projects-file-open"
                                  onClick={() => setPreviewFile(file)}
                                  title={file.originalName}
                                >
                                  <span className="projects-file-kind" aria-hidden="true">
                                    {kindShort(file.kind)}
                                  </span>
                                  <span className="projects-file-name">{file.originalName}</span>
                                </button>
                                <button
                                  type="button"
                                  className="projects-file-delete"
                                  aria-label={`Remove ${file.originalName}`}
                                  onClick={() => void onDeleteFile(file.id)}
                                >
                                  ×
                                </button>
                              </li>
                            ))}
                          </ul>
                        )}
                      </div>
                    ) : null}
                  </li>
                );
              })}
            </ul>
          ) : !creating ? (
            <p className="projects-section-empty">No projects yet. Use + to create one.</p>
          ) : null}
        </div>
      ) : null}

      {previewFile ? (
        <FilePreviewModal file={previewFile} onClose={() => setPreviewFile(null)} />
      ) : null}
    </section>
  );
}

function kindShort(kind: string) {
  if (kind === "image") return "IMG";
  if (kind === "video") return "VID";
  if (kind === "audio") return "AUD";
  return "DOC";
}

function FolderIcon() {
  return (
    <svg width="14" height="14" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="M3 7.5A2.5 2.5 0 0 1 5.5 5H9l2 2h7.5A2.5 2.5 0 0 1 21 9.5v7A2.5 2.5 0 0 1 18.5 19h-13A2.5 2.5 0 0 1 3 16.5v-9Z"
        stroke="currentColor"
        strokeWidth="1.7"
        strokeLinejoin="round"
      />
    </svg>
  );
}

function PlusSmallIcon() {
  return (
    <svg width="14" height="14" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path d="M12 5v14M5 12h14" stroke="currentColor" strokeWidth="2" strokeLinecap="round" />
    </svg>
  );
}

function ChevronIcon({ open }: { open: boolean }) {
  return (
    <svg
      width="10"
      height="10"
      viewBox="0 0 24 24"
      fill="none"
      aria-hidden="true"
      style={{
        transform: open ? "rotate(90deg)" : "rotate(0deg)",
        transition: "transform 0.15s ease",
      }}
    >
      <path d="m9 6 6 6-6 6" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" />
    </svg>
  );
}

function TrashIcon() {
  return (
    <svg width="12" height="12" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="M5 7h14M10 11v6M14 11v6M9 7l1-2h4l1 2M7 7l1 12a2 2 0 0 0 2 2h4a2 2 0 0 0 2-2l1-12"
        stroke="currentColor"
        strokeWidth="1.7"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  );
}
