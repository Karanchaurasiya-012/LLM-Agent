"use client";

import { useEffect, useState } from "react";

import {
  AuthApiError,
  enableConversationShare,
  getConversationShare,
  revokeConversationShare,
  type ShareLink,
} from "@/lib/api";

type ShareChatModalProps = {
  conversationId: string;
  conversationTitle: string;
  onClose: () => void;
};

async function copyText(text: string): Promise<boolean> {
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(text);
      return true;
    }
  } catch {
    // fall through
  }
  try {
    const area = document.createElement("textarea");
    area.value = text;
    area.setAttribute("readonly", "");
    area.style.position = "fixed";
    area.style.left = "-9999px";
    document.body.appendChild(area);
    area.select();
    const ok = document.execCommand("copy");
    document.body.removeChild(area);
    return ok;
  } catch {
    return false;
  }
}

function absoluteShareUrl(sharePath: string | null | undefined): string {
  if (!sharePath) return "";
  if (typeof window === "undefined") return sharePath;
  return `${window.location.origin}${sharePath}`;
}

export function ShareChatModal({
  conversationId,
  conversationTitle,
  onClose,
}: ShareChatModalProps) {
  const [link, setLink] = useState<ShareLink | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [copied, setCopied] = useState(false);

  useEffect(() => {
    let cancelled = false;
    setLoading(true);
    setError("");
    void getConversationShare(conversationId)
      .then((data) => {
        if (!cancelled) setLink(data);
      })
      .catch((err) => {
        if (!cancelled) {
          setError(
            err instanceof AuthApiError
              ? err.message
              : "Could not load share status"
          );
        }
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [conversationId]);

  useEffect(() => {
    function onKey(event: KeyboardEvent) {
      if (event.key === "Escape") onClose();
    }
    document.addEventListener("keydown", onKey);
    return () => document.removeEventListener("keydown", onKey);
  }, [onClose]);

  const shareUrl = absoluteShareUrl(link?.sharePath);

  async function createOrRefresh(rotate: boolean) {
    setBusy(true);
    setError("");
    setCopied(false);
    try {
      const next = await enableConversationShare(conversationId, rotate);
      setLink(next);
      const url = absoluteShareUrl(next.sharePath);
      if (url && (await copyText(url))) {
        setCopied(true);
        window.setTimeout(() => setCopied(false), 1800);
      }
    } catch (err) {
      setError(
        err instanceof AuthApiError
          ? err.message
          : "Could not create share link"
      );
    } finally {
      setBusy(false);
    }
  }

  async function handleCopy() {
    if (!shareUrl) return;
    const ok = await copyText(shareUrl);
    if (ok) {
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1800);
    } else {
      setError("Could not copy link. Select and copy it manually.");
    }
  }

  async function handleRevoke() {
    setBusy(true);
    setError("");
    setCopied(false);
    try {
      const next = await revokeConversationShare(conversationId);
      setLink(next);
    } catch (err) {
      setError(
        err instanceof AuthApiError
          ? err.message
          : "Could not stop sharing"
      );
    } finally {
      setBusy(false);
    }
  }

  return (
    <div
      className="share-modal"
      role="dialog"
      aria-modal="true"
      aria-label="Share chat"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) onClose();
      }}
    >
      <div className="share-modal-card">
        <div className="share-modal-head">
          <div>
            <h2>Share chat</h2>
            <p>Anyone with the link can view this chat (read-only).</p>
          </div>
          <button
            type="button"
            className="share-modal-close"
            aria-label="Close"
            onClick={onClose}
          >
            ×
          </button>
        </div>

        <p className="share-modal-title" title={conversationTitle}>
          {conversationTitle || "Untitled chat"}
        </p>

        {error ? (
          <div className="form-banner" role="alert">
            {error}
          </div>
        ) : null}

        {loading ? (
          <p className="share-modal-status">Loading…</p>
        ) : link?.enabled && shareUrl ? (
          <>
            <label className="share-link-field">
              <span>Public link</span>
              <div className="share-link-row">
                <input readOnly value={shareUrl} onFocus={(e) => e.target.select()} />
                <button
                  type="button"
                  className="btn-share-secondary"
                  onClick={() => void handleCopy()}
                  disabled={busy}
                >
                  {copied ? "Copied" : "Copy"}
                </button>
              </div>
            </label>
            <p className="share-modal-hint">
              Viewers don’t need an account. They can’t send messages or see your
              settings.
            </p>
            <div className="share-modal-actions">
              <button
                type="button"
                className="btn-share-secondary"
                disabled={busy}
                onClick={() => void createOrRefresh(true)}
              >
                New link
              </button>
              <button
                type="button"
                className="btn-share-danger"
                disabled={busy}
                onClick={() => void handleRevoke()}
              >
                Stop sharing
              </button>
            </div>
          </>
        ) : (
          <>
            <p className="share-modal-hint">
              Create a read-only link you can send to anyone. You can revoke it
              anytime.
            </p>
            <div className="share-modal-actions">
              <button
                type="button"
                className="btn-share-primary"
                disabled={busy}
                onClick={() => void createOrRefresh(false)}
              >
                {busy ? "Creating…" : "Create share link"}
              </button>
            </div>
          </>
        )}
      </div>
    </div>
  );
}
