"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";

import {
  AuthApiError,
  createCustomModel,
  deleteCustomModel,
  listCustomModels,
  listProviderModels,
  updateCustomModel,
} from "@/lib/api";
import { useAuth } from "@/context/AuthContext";
import {
  clearModelPrefs,
  readModelPrefs,
  writeModelPrefs,
} from "@/lib/modelPrefs";
import type { ProviderModel } from "@/types/chat";
import type { CustomModel } from "@/types/models";

type FormMode = "idle" | "create" | "edit";

type FormState = {
  name: string;
  baseUrl: string;
  apiKey: string;
};

const EMPTY_FORM: FormState = {
  name: "",
  baseUrl: "",
  apiKey: "",
};

function isValidHttpUrl(value: string): boolean {
  try {
    const url = new URL(value.trim());
    if (url.protocol !== "http:" && url.protocol !== "https:") return false;
    if (url.username || url.password) return false;
    if (!url.hostname) return false;
    return true;
  } catch {
    return false;
  }
}


function hostFromUrl(value: string): string {
  try {
    return new URL(value).host;
  } catch {
    return value;
  }
}

export function CustomModelsPanel({
  onDefaultChanged,
}: {
  onDefaultChanged?: () => void;
} = {}) {
  const { user } = useAuth();
  const [models, setModels] = useState<CustomModel[]>([]);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [mode, setMode] = useState<FormMode>("idle");
  const [editingId, setEditingId] = useState<string | null>(null);
  const [form, setForm] = useState<FormState>(EMPTY_FORM);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [error, setError] = useState("");
  const [deletingId, setDeletingId] = useState<string | null>(null);

  const [defaultProviderId, setDefaultProviderId] = useState("");
  const [defaultModelId, setDefaultModelId] = useState("");
  const [savedDefaultProviderId, setSavedDefaultProviderId] = useState("");
  const [savedDefaultModelId, setSavedDefaultModelId] = useState("");
  const [providerModels, setProviderModels] = useState<ProviderModel[]>([]);
  const [providerModelsLoading, setProviderModelsLoading] = useState(false);
  const [defaultSaved, setDefaultSaved] = useState(false);

  const loadModels = useCallback(async () => {
    setLoading(true);
    setError("");
    try {
      const data = await listCustomModels();
      setModels(data);
      const prefs = readModelPrefs(user?.id);
      if (prefs?.providerId && data.some((item) => item.id === prefs.providerId)) {
        setDefaultProviderId(prefs.providerId);
        setDefaultModelId(prefs.modelId);
        setSavedDefaultProviderId(prefs.providerId);
        setSavedDefaultModelId(prefs.modelId);
      } else if (data[0]) {
        setDefaultProviderId(data[0].id);
        setDefaultModelId(prefs?.modelId ?? "");
        setSavedDefaultProviderId("");
        setSavedDefaultModelId("");
      } else {
        setDefaultProviderId("");
        setDefaultModelId("");
        setSavedDefaultProviderId("");
        setSavedDefaultModelId("");
        clearModelPrefs(user?.id);
      }
    } catch (err) {
      setError(
        err instanceof AuthApiError
          ? err.message
          : "Could not load custom models"
      );
    } finally {
      setLoading(false);
    }
  }, [user?.id]);

  useEffect(() => {
    void loadModels();
  }, [loadModels]);

  useEffect(() => {
    if (!defaultProviderId) {
      setProviderModels([]);
      return;
    }

    let cancelled = false;
    setProviderModelsLoading(true);
    void listProviderModels(defaultProviderId)
      .then((items) => {
        if (cancelled) return;
        setProviderModels(items);
        setDefaultModelId((current) => {
          if (current && items.some((item) => item.id === current)) return current;
          const preferred = [
            "openai/gpt-4o",
            "openai/gpt-4o-mini",
            "gpt-4o",
            "gpt-4o-mini",
          ];
          const hit = preferred.find((id) => items.some((item) => item.id === id));
          return hit ?? items[0]?.id ?? "";
        });
      })
      .catch(() => {
        if (!cancelled) {
          setProviderModels([]);
          setDefaultModelId("");
        }
      })
      .finally(() => {
        if (!cancelled) setProviderModelsLoading(false);
      });

    return () => {
      cancelled = true;
    };
  }, [defaultProviderId]);

  function saveDefault(nextProviderId = defaultProviderId, nextModelId = defaultModelId) {
    if (!nextProviderId || !nextModelId) {
      setError("Choose a provider and model to set as default");
      return;
    }
    writeModelPrefs(
      { providerId: nextProviderId, modelId: nextModelId },
      user?.id
    );
    setDefaultProviderId(nextProviderId);
    setDefaultModelId(nextModelId);
    setSavedDefaultProviderId(nextProviderId);
    setSavedDefaultModelId(nextModelId);
    setDefaultSaved(true);
    setError("");
    onDefaultChanged?.();
    window.setTimeout(() => setDefaultSaved(false), 1600);
  }

  function applyPreset(kind: "openrouter" | "ollama") {
    openCreate();
    if (kind === "openrouter") {
      setForm({
        name: "OpenRouter",
        baseUrl: "https://openrouter.ai/api/v1",
        apiKey: "",
      });
    } else {
      setForm({
        name: "Ollama",
        baseUrl: "http://127.0.0.1:11434/v1",
        apiKey: "",
      });
    }
  }

  const savedDefaultProviderName =
    models.find((item) => item.id === savedDefaultProviderId)?.name ?? "";
  const dirtyDefault =
    defaultProviderId !== savedDefaultProviderId ||
    defaultModelId !== savedDefaultModelId;

  function openCreate() {
    setMode("create");
    setEditingId(null);
    setForm(EMPTY_FORM);
    setFieldErrors({});
    setError("");
  }

  function openEdit(model: CustomModel) {
    setMode("edit");
    setEditingId(model.id);
    setForm({
      name: model.name,
      baseUrl: model.baseUrl,
      apiKey: "",
    });
    setFieldErrors({});
    setError("");
  }

  function cancelForm() {
    setMode("idle");
    setEditingId(null);
    setForm(EMPTY_FORM);
    setFieldErrors({});
  }

  function validate(): boolean {
    const next: Record<string, string> = {};
    if (!form.name.trim()) next.name = "Name is required";
    else if (form.name.trim().length > 80) next.name = "Name is too long";

    if (!form.baseUrl.trim()) next.baseUrl = "API base URL is required";
    else if (!isValidHttpUrl(form.baseUrl)) {
      next.baseUrl = "Enter a valid http:// or https:// URL (no username/password in URL)";
    }

    if (form.apiKey.length > 500) next.apiKey = "API key is too long";

    setFieldErrors(next);
    return Object.keys(next).length === 0;
  }

  async function onSubmit(event: FormEvent) {
    event.preventDefault();
    setError("");
    if (!validate()) return;

    setSaving(true);
    try {
      const payload = {
        name: form.name.trim(),
        baseUrl: form.baseUrl.trim(),
        apiKey: form.apiKey.trim() || undefined,
      };

      if (mode === "create") {
        const created = await createCustomModel(payload);
        setModels((prev) => [created, ...prev]);
      } else if (mode === "edit" && editingId) {
        const updated = await updateCustomModel(editingId, payload);
        setModels((prev) =>
          prev.map((item) => (item.id === updated.id ? updated : item))
        );
      }

      cancelForm();
    } catch (err) {
      if (err instanceof AuthApiError) {
        if (err.fieldErrors) setFieldErrors(err.fieldErrors);
        setError(err.message);
      } else {
        setError("Could not save model. Please try again.");
      }
    } finally {
      setSaving(false);
    }
  }

  async function onDelete(model: CustomModel) {
    const confirmed = window.confirm(
      `Remove “${model.name}”? This cannot be undone.`
    );
    if (!confirmed) return;

    setDeletingId(model.id);
    setError("");
    try {
      await deleteCustomModel(model.id);
      const next = models.filter((item) => item.id !== model.id);
      setModels(next);
      if (editingId === model.id) cancelForm();
      if (savedDefaultProviderId === model.id) {
        clearModelPrefs(user?.id);
        setSavedDefaultProviderId("");
        setSavedDefaultModelId("");
        setDefaultProviderId(next[0]?.id ?? "");
        setDefaultModelId("");
        onDefaultChanged?.();
      } else if (defaultProviderId === model.id) {
        setDefaultProviderId(next[0]?.id ?? "");
        setDefaultModelId("");
      }
    } catch (err) {
      setError(
        err instanceof AuthApiError
          ? err.message
          : "Could not remove model"
      );
    } finally {
      setDeletingId(null);
    }
  }

  return (
    <section className="settings-panel models-panel">
      <header className="settings-panel-header models-header">
        <div>
          <p className="models-eyebrow">Setup</p>
          <h3>Models & providers</h3>
          <p>Add APIs once, then choose what new chats should use by default.</p>
        </div>
        {mode === "idle" && models.length > 0 ? (
          <button type="button" className="btn-add-model" onClick={openCreate}>
            <PlusIcon />
            Add provider
          </button>
        ) : null}
      </header>

      {error ? (
        <div className="form-banner models-banner" role="alert">
          {error}
        </div>
      ) : null}

      {mode !== "idle" ? (
        <form className="model-form" onSubmit={onSubmit} noValidate>
          <div className="model-form-head">
            <div>
              <p className="model-form-title">
                {mode === "create" ? "Add provider" : "Edit provider"}
              </p>
              <p className="model-form-sub">
                Use any OpenAI-compatible base URL. Local Ollama usually needs no
                API key.
              </p>
            </div>
          </div>

          {mode === "create" ? (
            <div className="model-presets" aria-label="Quick presets">
              <button
                type="button"
                className="model-preset"
                onClick={() => applyPreset("openrouter")}
                disabled={saving}
              >
                <strong>OpenRouter</strong>
                <small>Cloud models</small>
              </button>
              <button
                type="button"
                className="model-preset"
                onClick={() => applyPreset("ollama")}
                disabled={saving}
              >
                <strong>Ollama</strong>
                <small>Local models</small>
              </button>
            </div>
          ) : null}

          <label className="model-field">
            <span>Display name</span>
            <input
              type="text"
              value={form.name}
              onChange={(e) => setForm((f) => ({ ...f, name: e.target.value }))}
              placeholder="OpenRouter"
              maxLength={80}
              disabled={saving}
              autoFocus
            />
            {fieldErrors.name ? (
              <em className="model-field-error">{fieldErrors.name}</em>
            ) : null}
          </label>

          <label className="model-field">
            <span>API base URL</span>
            <input
              type="url"
              value={form.baseUrl}
              onChange={(e) =>
                setForm((f) => ({ ...f, baseUrl: e.target.value }))
              }
              placeholder="https://openrouter.ai/api/v1"
              maxLength={500}
              disabled={saving}
            />
            {fieldErrors.baseUrl ? (
              <em className="model-field-error">{fieldErrors.baseUrl}</em>
            ) : (
              <em className="model-field-hint">
                Public http(s) only — localhost/private/metadata blocked by SSRF
                guard (local Ollama allowed in local/dev)
              </em>
            )}
          </label>

          <label className="model-field">
            <span>API key</span>
            <input
              type="password"
              value={form.apiKey}
              onChange={(e) =>
                setForm((f) => ({ ...f, apiKey: e.target.value }))
              }
              placeholder={
                mode === "edit"
                  ? "Leave blank to keep current key"
                  : "Optional for local · required for OpenRouter"
              }
              maxLength={500}
              disabled={saving}
              autoComplete="off"
            />
            {fieldErrors.apiKey ? (
              <em className="model-field-error">{fieldErrors.apiKey}</em>
            ) : null}
          </label>

          <div className="model-form-actions">
            <button
              type="button"
              className="btn-ghost-sm"
              onClick={cancelForm}
              disabled={saving}
            >
              Cancel
            </button>
            <button type="submit" className="btn-primary-sm" disabled={saving}>
              {saving
                ? "Saving…"
                : mode === "create"
                  ? "Save provider"
                  : "Update provider"}
            </button>
          </div>
        </form>
      ) : null}

      {loading ? (
        <div className="models-loading" aria-live="polite">
          <span className="models-loading-dot" />
          Loading providers…
        </div>
      ) : null}

      {!loading && models.length === 0 && mode === "idle" ? (
        <div className="models-empty">
          <div className="models-empty-visual" aria-hidden="true">
            <div className="models-empty-glow" />
            <div className="models-empty-icon">
              <ServerIcon />
            </div>
          </div>
          <p className="models-empty-title">Connect your first provider</p>
          <p className="models-empty-copy">
            Start with OpenRouter for cloud models, or Ollama for local chat.
          </p>
          <div className="model-presets models-empty-presets">
            <button
              type="button"
              className="model-preset"
              onClick={() => applyPreset("openrouter")}
            >
              <strong>OpenRouter</strong>
              <small>GPT-4o & more</small>
            </button>
            <button
              type="button"
              className="model-preset"
              onClick={() => applyPreset("ollama")}
            >
              <strong>Ollama</strong>
              <small>localhost:11434</small>
            </button>
          </div>
          <button type="button" className="btn-add-model" onClick={openCreate}>
            <PlusIcon />
            Add custom URL
          </button>
        </div>
      ) : null}

      {!loading && models.length > 0 && mode === "idle" ? (
        <>
          <div className="default-model-panel">
            <div className="default-model-top">
              <div>
                <p className="default-model-kicker">For new chats</p>
                <h4>Default model</h4>
                <p>This is what LLM Agent uses when you start a new chat.</p>
              </div>
              {savedDefaultProviderId && savedDefaultModelId ? (
                <div className="default-model-current" aria-live="polite">
                  <span>Active default</span>
                  <strong>
                    {savedDefaultProviderName || "Provider"}
                  </strong>
                  <small title={savedDefaultModelId}>{savedDefaultModelId}</small>
                </div>
              ) : (
                <div className="default-model-current is-empty">
                  <span>No default yet</span>
                  <strong>Choose below</strong>
                </div>
              )}
            </div>

            <div className="default-model-grid">
              <label className="model-field">
                <span>1. Provider</span>
                <select
                  value={defaultProviderId}
                  onChange={(e) => {
                    setDefaultProviderId(e.target.value);
                    setDefaultModelId("");
                  }}
                >
                  {models.map((model) => (
                    <option key={model.id} value={model.id}>
                      {model.name}
                    </option>
                  ))}
                </select>
              </label>
              <label className="model-field">
                <span>2. Model</span>
                <select
                  value={defaultModelId}
                  onChange={(e) => setDefaultModelId(e.target.value)}
                  disabled={providerModelsLoading || providerModels.length === 0}
                >
                  {providerModelsLoading ? (
                    <option value="">Loading models…</option>
                  ) : providerModels.length === 0 ? (
                    <option value="">No models found</option>
                  ) : (
                    providerModels.map((item) => (
                      <option key={item.id} value={item.id}>
                        {item.id}
                      </option>
                    ))
                  )}
                </select>
              </label>
            </div>

            <div className="default-model-footer">
              <p className="default-model-hint">
                {dirtyDefault
                  ? "You have unsaved changes."
                  : "Default is up to date."}
              </p>
              <button
                type="button"
                className={`btn-primary-sm default-model-save ${defaultSaved ? "is-saved" : ""}`}
                onClick={() => saveDefault()}
                disabled={
                  !defaultProviderId ||
                  !defaultModelId ||
                  providerModelsLoading ||
                  (!dirtyDefault && !defaultSaved)
                }
              >
                {defaultSaved ? "Saved" : "Save default"}
              </button>
            </div>
          </div>

          <div className="model-list-head">
            <h4>Your providers</h4>
            <p>{models.length} connected</p>
          </div>

          <ul className="model-list" aria-label="Saved custom models">
            {models.map((model) => {
              const isDefault = savedDefaultProviderId === model.id;
              return (
                <li
                  key={model.id}
                  className={`model-card ${isDefault ? "is-default-card" : ""} ${
                    editingId === model.id ? "is-editing" : ""
                  }`}
                >
                  <div className="model-card-icon" aria-hidden="true">
                    <ServerIcon />
                  </div>
                  <div className="model-card-main">
                    <div className="model-card-top">
                      <p className="model-card-name">{model.name}</p>
                      {isDefault ? (
                        <span className="model-pill is-default">Default</span>
                      ) : null}
                      <span
                        className={`model-pill ${model.hasApiKey ? "is-secure" : "is-open"}`}
                      >
                        {model.hasApiKey ? "API key" : "No key"}
                      </span>
                    </div>
                    <p className="model-card-host">{hostFromUrl(model.baseUrl)}</p>
                    {isDefault && savedDefaultModelId ? (
                      <p className="model-card-default-model" title={savedDefaultModelId}>
                        Default model · {savedDefaultModelId}
                      </p>
                    ) : null}
                  </div>
                  <div className="model-card-actions">
                    {!isDefault ? (
                      <button
                        type="button"
                        className="btn-ghost-sm"
                        onClick={() => {
                          setDefaultProviderId(model.id);
                          setDefaultModelId("");
                        }}
                        disabled={saving || deletingId === model.id}
                      >
                        Use here
                      </button>
                    ) : null}
                    <button
                      type="button"
                      className="btn-ghost-sm"
                      onClick={() => openEdit(model)}
                      disabled={saving || deletingId === model.id}
                    >
                      <EditIcon />
                      Edit
                    </button>
                    <button
                      type="button"
                      className="btn-danger-sm"
                      onClick={() => void onDelete(model)}
                      disabled={saving || deletingId === model.id}
                    >
                      <TrashIcon />
                      {deletingId === model.id ? "…" : "Remove"}
                    </button>
                  </div>
                </li>
              );
            })}
          </ul>
        </>
      ) : null}
    </section>
  );
}

function PlusIcon() {
  return (
    <svg width="16" height="16" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="M12 5v14M5 12h14"
        stroke="currentColor"
        strokeWidth="2"
        strokeLinecap="round"
      />
    </svg>
  );
}

function ServerIcon() {
  return (
    <svg width="20" height="20" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <rect
        x="3"
        y="4"
        width="18"
        height="6"
        rx="2"
        stroke="currentColor"
        strokeWidth="1.7"
      />
      <rect
        x="3"
        y="14"
        width="18"
        height="6"
        rx="2"
        stroke="currentColor"
        strokeWidth="1.7"
      />
      <circle cx="7" cy="7" r="1" fill="currentColor" />
      <circle cx="7" cy="17" r="1" fill="currentColor" />
    </svg>
  );
}

function EditIcon() {
  return (
    <svg width="14" height="14" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="M4 20h4l10.5-10.5a2.1 2.1 0 0 0-3-3L5 17v3Z"
        stroke="currentColor"
        strokeWidth="1.7"
        strokeLinejoin="round"
      />
      <path
        d="M12.5 6.5l3 3"
        stroke="currentColor"
        strokeWidth="1.7"
        strokeLinecap="round"
      />
    </svg>
  );
}

function TrashIcon() {
  return (
    <svg width="14" height="14" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="M4 7h16M9 7V5a1 1 0 0 1 1-1h4a1 1 0 0 1 1 1v2m-9 0 1 12a2 2 0 0 0 2 2h6a2 2 0 0 0 2-2l1-12"
        stroke="currentColor"
        strokeWidth="1.7"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  );
}
