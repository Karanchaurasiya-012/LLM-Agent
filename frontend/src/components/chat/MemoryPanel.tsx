"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";

import {
  AuthApiError,
  addMemoryEntry,
  clearMemoryEntries,
  deleteMemoryEntry,
  getMemoryProfile,
  setMemoryEnabled,
  updateMemoryEntry,
} from "@/lib/api";
import type { MemoryEntry, MemoryProfile } from "@/types/memory";

const EMPTY_PROFILE: MemoryProfile = {
  enabled: true,
  entries: [],
  maxEntries: 50,
  maxContentLength: 500,
};

export function MemoryPanel() {
  const [profile, setProfile] = useState<MemoryProfile>(EMPTY_PROFILE);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [toggling, setToggling] = useState(false);
  const [error, setError] = useState("");
  const [draft, setDraft] = useState("");
  const [editingId, setEditingId] = useState<string | null>(null);
  const [editDraft, setEditDraft] = useState("");
  const [busyId, setBusyId] = useState<string | null>(null);

  const applyProfile = useCallback((next: MemoryProfile) => {
    setProfile({
      enabled: Boolean(next.enabled),
      entries: Array.isArray(next.entries) ? next.entries : [],
      maxEntries: next.maxEntries ?? 50,
      maxContentLength: next.maxContentLength ?? 500,
    });
  }, []);

  const load = useCallback(async () => {
    setLoading(true);
    setError("");
    try {
      applyProfile(await getMemoryProfile());
    } catch (err) {
      setError(
        err instanceof AuthApiError
          ? err.message
          : "Could not load memory"
      );
    } finally {
      setLoading(false);
    }
  }, [applyProfile]);

  useEffect(() => {
    void load();
  }, [load]);

  async function onToggleEnabled() {
    setToggling(true);
    setError("");
    try {
      applyProfile(await setMemoryEnabled(!profile.enabled));
    } catch (err) {
      setError(
        err instanceof AuthApiError
          ? err.message
          : "Could not update memory setting"
      );
    } finally {
      setToggling(false);
    }
  }

  async function onAdd(event: FormEvent) {
    event.preventDefault();
    const content = draft.trim();
    if (!content) {
      setError("Write something to remember first.");
      return;
    }
    if (content.length > profile.maxContentLength) {
      setError(`Keep it under ${profile.maxContentLength} characters.`);
      return;
    }
    setSaving(true);
    setError("");
    try {
      applyProfile(await addMemoryEntry(content));
      setDraft("");
    } catch (err) {
      setError(
        err instanceof AuthApiError ? err.message : "Could not save memory"
      );
    } finally {
      setSaving(false);
    }
  }

  function startEdit(entry: MemoryEntry) {
    setEditingId(entry.id);
    setEditDraft(entry.content);
    setError("");
  }

  function cancelEdit() {
    setEditingId(null);
    setEditDraft("");
  }

  async function onSaveEdit(event: FormEvent) {
    event.preventDefault();
    if (!editingId) return;
    const content = editDraft.trim();
    if (!content) {
      setError("Memory cannot be empty.");
      return;
    }
    setBusyId(editingId);
    setError("");
    try {
      applyProfile(await updateMemoryEntry(editingId, content));
      cancelEdit();
    } catch (err) {
      setError(
        err instanceof AuthApiError ? err.message : "Could not update memory"
      );
    } finally {
      setBusyId(null);
    }
  }

  async function onDelete(id: string) {
    setBusyId(id);
    setError("");
    try {
      applyProfile(await deleteMemoryEntry(id));
      if (editingId === id) cancelEdit();
    } catch (err) {
      setError(
        err instanceof AuthApiError ? err.message : "Could not delete memory"
      );
    } finally {
      setBusyId(null);
    }
  }

  async function onClearAll() {
    if (profile.entries.length === 0) return;
    if (!window.confirm("Clear all saved memories for this account?")) return;
    setSaving(true);
    setError("");
    try {
      applyProfile(await clearMemoryEntries());
      cancelEdit();
    } catch (err) {
      setError(
        err instanceof AuthApiError ? err.message : "Could not clear memories"
      );
    } finally {
      setSaving(false);
    }
  }

  const atLimit = profile.entries.length >= profile.maxEntries;

  return (
    <section className="settings-panel memory-panel">
      <header className="settings-panel-header models-header">
        <p className="models-eyebrow">Personalization</p>
        <h3>Memory</h3>
        <p>
          Save lasting facts about you. When Memory is on, the assistant uses
          them automatically in every chat — no need to repeat yourself.
        </p>
      </header>

      {error ? (
        <div className="form-banner models-banner" role="alert">
          {error}
        </div>
      ) : null}

      <div className="memory-toggle-row">
        <div>
          <strong>Use memory in chat</strong>
          <small>
            {profile.enabled
              ? "On — saved notes are sent with each reply."
              : "Off — notes are kept but not used until you turn this on."}
          </small>
        </div>
        <button
          type="button"
          className={`memory-switch ${profile.enabled ? "is-on" : ""}`}
          role="switch"
          aria-checked={profile.enabled}
          disabled={loading || toggling}
          onClick={() => void onToggleEnabled()}
        >
          <span className="memory-switch-knob" aria-hidden="true" />
          <span className="sr-only">
            {profile.enabled ? "Memory on" : "Memory off"}
          </span>
        </button>
      </div>

      <form className="model-form memory-form" onSubmit={onAdd}>
        <label className="model-field">
          <span>Add a memory</span>
          <textarea
            value={draft}
            onChange={(event) => setDraft(event.target.value)}
            placeholder='e.g. "Prefer short answers in Hindi"'
            rows={3}
            maxLength={profile.maxContentLength}
            disabled={loading || saving || atLimit}
          />
          <small>
            {draft.trim().length}/{profile.maxContentLength}
            {atLimit
              ? ` · Limit reached (${profile.maxEntries}). Delete one to add more.`
              : ` · ${profile.entries.length}/${profile.maxEntries} used`}
          </small>
        </label>
        <div className="memory-form-actions">
          <button
            type="submit"
            className="btn-primary-sm"
            disabled={loading || saving || atLimit || !draft.trim()}
          >
            {saving ? "Saving…" : "Save memory"}
          </button>
          {profile.entries.length > 0 ? (
            <button
              type="button"
              className="btn-ghost-sm"
              disabled={loading || saving}
              onClick={() => void onClearAll()}
            >
              Clear all
            </button>
          ) : null}
        </div>
      </form>

      {loading ? (
        <p className="models-loading">Loading memories…</p>
      ) : profile.entries.length === 0 ? (
        <div className="models-empty">
          <p>No memories yet. Add preferences, your name, or how you like answers.</p>
        </div>
      ) : (
        <ul className="memory-list" aria-label="Saved memories">
          {profile.entries.map((entry) => (
            <li key={entry.id} className="memory-item">
              {editingId === entry.id ? (
                <form className="memory-edit-form" onSubmit={onSaveEdit}>
                  <textarea
                    value={editDraft}
                    onChange={(event) => setEditDraft(event.target.value)}
                    rows={3}
                    maxLength={profile.maxContentLength}
                    disabled={busyId === entry.id}
                    autoFocus
                  />
                  <div className="memory-item-actions">
                    <button
                      type="submit"
                      className="btn-primary-sm"
                      disabled={busyId === entry.id || !editDraft.trim()}
                    >
                      Save
                    </button>
                    <button
                      type="button"
                      className="btn-ghost-sm"
                      disabled={busyId === entry.id}
                      onClick={cancelEdit}
                    >
                      Cancel
                    </button>
                  </div>
                </form>
              ) : (
                <>
                  <p className="memory-item-text">{entry.content}</p>
                  <div className="memory-item-actions">
                    <button
                      type="button"
                      className="btn-ghost-sm"
                      disabled={busyId === entry.id}
                      onClick={() => startEdit(entry)}
                    >
                      Edit
                    </button>
                    <button
                      type="button"
                      className="btn-danger-sm"
                      disabled={busyId === entry.id}
                      onClick={() => void onDelete(entry.id)}
                    >
                      {busyId === entry.id ? "…" : "Remove"}
                    </button>
                  </div>
                </>
              )}
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
