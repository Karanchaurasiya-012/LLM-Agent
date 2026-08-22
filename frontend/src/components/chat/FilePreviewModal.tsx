"use client";

import { useEffect, useState } from "react";

import { fileDownloadUrl } from "@/lib/api";

export type PreviewableFile = {
  id: string;
  originalName: string;
  contentType: string;
  sizeBytes: number;
  kind: string;
  url?: string;
};

type FilePreviewModalProps = {
  file: PreviewableFile;
  onClose: () => void;
};

export function FilePreviewModal({ file, onClose }: FilePreviewModalProps) {
  const [mediaUrl, setMediaUrl] = useState("");
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState("");
  const [frameFailed, setFrameFailed] = useState(false);

  const name = file.originalName;
  const contentType = file.contentType;
  const kind = normalizeKind(file.kind, contentType);
  const pdf = isPdfFile(name, contentType);
  const kindLabel = pdf ? "PDF" : kind.toUpperCase();
  const sizeLabel = formatBytes(file.sizeBytes);

  useEffect(() => {
    if (!file) return;
    const onKey = (event: KeyboardEvent) => {
      if (event.key === "Escape") onClose();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [file, onClose]);

  useEffect(() => {
    let objectUrl = "";
    let cancelled = false;
    setLoading(true);
    setLoadError("");
    setFrameFailed(false);
    setMediaUrl("");

    const href = file.url
      ? file.url.startsWith("http")
        ? file.url
        : `${process.env.NEXT_PUBLIC_API_URL ?? "http://localhost:8080"}${file.url}`
      : fileDownloadUrl(file.id);
    const token = localStorage.getItem("llm_agent_access_token");

    void fetch(href, {
      headers: token ? { Authorization: `Bearer ${token}` } : {},
    })
      .then((res) => {
        if (!res.ok) throw new Error("Preview failed");
        return res.blob();
      })
      .then((blob) => {
        if (cancelled) return;
        const typed =
          pdf && blob.type !== "application/pdf"
            ? new Blob([blob], { type: "application/pdf" })
            : blob;
        objectUrl = URL.createObjectURL(typed);
        setMediaUrl(objectUrl);
      })
      .catch(() => {
        if (!cancelled) setLoadError("Could not load preview");
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });

    return () => {
      cancelled = true;
      if (objectUrl) URL.revokeObjectURL(objectUrl);
    };
  }, [file, pdf]);

  function openExternal() {
    if (!mediaUrl) return;
    window.open(mediaUrl, "_blank", "noopener,noreferrer");
  }

  return (
    <div className="preview-modal" role="dialog" aria-modal="true" aria-label="File preview">
      <button
        type="button"
        className="preview-modal-backdrop"
        aria-label="Close preview"
        onClick={onClose}
      />
      <div className={`preview-modal-card ${pdf ? "is-pdf" : ""}`}>
        <header className="preview-modal-header">
          <div>
            <strong title={name}>{name}</strong>
            <p>
              {kindLabel} · {sizeLabel}
            </p>
          </div>
          <div className="preview-modal-actions">
            {mediaUrl && (pdf || kind === "file") ? (
              <button type="button" className="btn-ghost-sm" onClick={openExternal}>
                Open
              </button>
            ) : null}
            <button type="button" className="btn-primary-sm" onClick={onClose}>
              Close
            </button>
          </div>
        </header>

        <div className={`preview-modal-body ${pdf ? "is-pdf" : ""}`}>
          {loading ? <p className="preview-modal-status">Loading preview…</p> : null}
          {loadError ? <p className="preview-modal-status is-error">{loadError}</p> : null}

          {!loading && !loadError && kind === "image" && mediaUrl ? (
            // eslint-disable-next-line @next/next/no-img-element
            <img src={mediaUrl} alt={name} className="preview-media" />
          ) : null}

          {!loading && !loadError && kind === "video" && mediaUrl ? (
            <video src={mediaUrl} controls className="preview-media" />
          ) : null}

          {!loading && !loadError && kind === "audio" && mediaUrl ? (
            <audio src={mediaUrl} controls className="preview-audio" />
          ) : null}

          {!loading && !loadError && pdf && mediaUrl && !frameFailed ? (
            <iframe
              title={`Preview ${name}`}
              src={`${mediaUrl}#toolbar=1&navpanes=0`}
              className="preview-pdf-frame"
              onError={() => setFrameFailed(true)}
            />
          ) : null}

          {!loading && !loadError && pdf && mediaUrl && frameFailed ? (
            <div className="preview-file-card">
              <span aria-hidden="true">DOC</span>
              <div>
                <strong>{name}</strong>
                <p>Inline PDF preview is blocked in this browser.</p>
                <button type="button" className="btn-primary-sm" onClick={openExternal}>
                  Open PDF
                </button>
              </div>
            </div>
          ) : null}

          {!loading && !loadError && kind === "file" && !pdf ? (
            <div className="preview-file-card">
              <span aria-hidden="true">{kindIcon(contentType, kind)}</span>
              <div>
                <strong>{name}</strong>
                <p>
                  {mediaUrl
                    ? "Preview isn’t available for this file type. Use Open to view it."
                    : "Could not load this file."}
                </p>
                {mediaUrl ? (
                  <button type="button" className="btn-primary-sm" onClick={openExternal}>
                    Open file
                  </button>
                ) : null}
              </div>
            </div>
          ) : null}
        </div>
      </div>
    </div>
  );
}

function normalizeKind(kind?: string, contentType?: string) {
  const k = (kind || "").toLowerCase();
  const type = (contentType || "").toLowerCase();
  if (k === "image" || type.startsWith("image/")) return "image" as const;
  if (k === "video" || type.startsWith("video/")) return "video" as const;
  if (k === "audio" || type.startsWith("audio/")) return "audio" as const;
  return "file" as const;
}

function isPdfFile(name?: string, contentType?: string) {
  const type = (contentType || "").toLowerCase();
  const ext = (name || "").includes(".")
    ? (name || "").split(".").pop()?.toLowerCase()
    : "";
  return type.includes("pdf") || ext === "pdf";
}

function formatBytes(bytes: number) {
  if (!Number.isFinite(bytes) || bytes <= 0) return "0 B";
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

function kindIcon(contentType?: string, kind?: string) {
  const type = (contentType || "").toLowerCase();
  const k = (kind || "").toLowerCase();
  if (type.startsWith("image/") || k === "image") return "IMG";
  if (type.startsWith("audio/") || k === "audio") return "AUD";
  if (type.startsWith("video/") || k === "video") return "VID";
  if (type.includes("pdf") || k === "document" || k === "file") return "DOC";
  return "FILE";
}
