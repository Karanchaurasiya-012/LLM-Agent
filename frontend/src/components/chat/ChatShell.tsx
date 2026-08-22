"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { useRouter } from "next/navigation";

import { ChatMain } from "@/components/chat/ChatMain";
import { ProjectsSection } from "@/components/chat/ProjectsSection";
import { SettingsModal } from "@/components/chat/SettingsModal";
import { useTheme } from "@/context/ThemeContext";
import { useAuth } from "@/context/AuthContext";
import {
  AuthApiError,
  createConversation,
  createProject,
  deleteConversation,
  deleteProject,
  deleteProjectFile,
  editResendChat,
  exportConversationMarkdown,
  friendlyApiMessage,
  generateImage,
  getConversation,
  getProject,
  listConversations,
  listCustomModels,
  listProjects,
  listProviderModels,
  normalizeChatError,
  regenerateChat,
  renameConversation,
  streamChat,
  uploadFiles,
  uploadProjectFiles,
} from "@/lib/api";
import { buildChatMarkdown, downloadMarkdownFile } from "@/lib/exportChat";
import { readModelPrefs, writeModelPrefs } from "@/lib/modelPrefs";
import type {
  ChatAttachment,
  ChatMessage,
  Conversation,
  ProviderModel,
} from "@/types/chat";
import type { CustomModel } from "@/types/models";
import type { Project, ProjectFile } from "@/types/project";

const HIDDEN_LIBRARY_NAME = "__library__";

function getInitial(name: string) {
  const trimmed = name.trim();
  return trimmed ? trimmed.charAt(0).toUpperCase() : "?";
}

function getFirstName(name: string) {
  return name.trim().split(/\s+/)[0] || "User";
}

function tempId(prefix: string) {
  return `${prefix}-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
}

function isLocalMessageId(id: string) {
  return (
    id.startsWith("user-") ||
    id.startsWith("assistant-") ||
    id.startsWith("pending-") ||
    id.startsWith("regen-") ||
    id.startsWith("stream-") ||
    id.startsWith("edit-")
  );
}

function makeTitle(content: string) {
  const compact = content.trim().replace(/\s+/g, " ");
  if (compact.length <= 48) return compact || "New chat";
  return `${compact.slice(0, 48).trim()}…`;
}

function providerKind(
  provider: CustomModel | undefined
): "ollama" | "openrouter" | "gemini" | "openai" | "other" {
  const haystack = `${provider?.name ?? ""} ${provider?.baseUrl ?? ""}`.toLowerCase();
  if (haystack.includes("ollama") || haystack.includes(":11434")) return "ollama";
  if (haystack.includes("openrouter")) return "openrouter";
  if (haystack.includes("gemini") || haystack.includes("googleapis")) {
    return "gemini";
  }
  if (haystack.includes("openai") || haystack.includes("api.openai.com")) {
    return "openai";
  }
  return "other";
}

function fallbackModelForProvider(provider: CustomModel | undefined): string {
  switch (providerKind(provider)) {
    case "ollama":
      return "llama3.2";
    case "openrouter":
      return "openai/gpt-4o-mini";
    case "gemini":
      return "gemini-2.0-flash";
    case "openai":
      return "gpt-4o-mini";
    default:
      return "gpt-4o-mini";
  }
}

/** Reject admin/OpenRouter model ids when the active provider is Ollama, etc. */
function isModelCompatibleWithProvider(
  modelId: string | null | undefined,
  provider: CustomModel | undefined
): boolean {
  const id = (modelId || "").trim();
  if (!id || !provider) return false;
  const kind = providerKind(provider);
  const lower = id.toLowerCase();

  if (kind === "ollama") {
    // Ollama local tags never look like OpenRouter "vendor/model" routes.
    if (lower.includes("/")) return false;
    if (lower.startsWith("openai/") || lower.startsWith("google/")) return false;
    if (lower.startsWith("gemini-")) return false;
    return true;
  }
  if (kind === "openrouter") {
    return lower.includes("/") || lower.startsWith("openrouter/");
  }
  if (kind === "gemini") {
    return lower.includes("gemini");
  }
  if (kind === "openai") {
    return !lower.includes("/") || lower.startsWith("gpt-") || lower.startsWith("o1");
  }
  return true;
}

/** Safe prefs model id — never treat `undefined === undefined` as a match. */
function prefsModelForProvider(
  prefs: { providerId: string; modelId: string } | null,
  providerId: string | null | undefined
): string {
  if (!prefs?.providerId || !providerId) return "";
  return prefs.providerId === providerId ? prefs.modelId : "";
}

function pickModelForProvider(
  provider: CustomModel | undefined,
  available: ProviderModel[],
  candidates: Array<string | null | undefined>
): string {
  if (!provider) return "";

  for (const raw of candidates) {
    const id = (raw || "").trim();
    if (!id) continue;
    if (available.length > 0) {
      if (available.some((item) => item.id === id)) return id;
      continue;
    }
    if (isModelCompatibleWithProvider(id, provider)) return id;
  }

  if (available.length > 0) {
    const preferredByKind: Record<string, string[]> = {
      ollama: ["llama3.2", "llama3.1", "llama3", "mistral", "phi3", "qwen2.5"],
      openrouter: [
        "openai/gpt-4o-mini",
        "openai/gpt-4o",
        "google/gemini-2.0-flash-001",
      ],
      gemini: ["gemini-2.0-flash", "gemini-1.5-flash"],
      openai: ["gpt-4o-mini", "gpt-4o", "gpt-4.1-mini"],
      other: ["gpt-4o-mini", "llama3.2"],
    };
    const preferred = preferredByKind[providerKind(provider)] ?? preferredByKind.other;
    const hit = preferred.find((id) => available.some((item) => item.id === id));
    if (hit) return hit;
    return available[0].id;
  }

  return fallbackModelForProvider(provider);
}

type LiveStream = {
  controller: AbortController;
  conversationId: string;
  assistantLocalId: string;
};

export function ChatShell() {
  const router = useRouter();
  const { user, isReady, isAdmin, logout } = useAuth();
  const { theme, toggleTheme } = useTheme();
  const [menuOpen, setMenuOpen] = useState(false);
  const [settingsOpen, setSettingsOpen] = useState(false);

  const canShowSettings = isAdmin || Boolean(user?.uiPermissions?.showSettings);
  const canShowDarkMode = isAdmin || Boolean(user?.uiPermissions?.showDarkMode);
  const canShowLogout = isAdmin || Boolean(user?.uiPermissions?.showLogout);
  const hasMenuActions = canShowSettings || canShowDarkMode || canShowLogout;
  const menuRef = useRef<HTMLDivElement>(null);

  const [providers, setProviders] = useState<CustomModel[]>([]);
  const [availableModels, setAvailableModels] = useState<ProviderModel[]>([]);
  const [modelsLoading, setModelsLoading] = useState(false);
  const [selectedProviderId, setSelectedProviderId] = useState("");
  const [selectedModel, setSelectedModel] = useState("");

  const [conversations, setConversations] = useState<Conversation[]>([]);
  const [activeConversationId, setActiveConversationId] = useState<string | null>(
    null
  );
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [streamingById, setStreamingById] = useState<Record<string, true>>({});
  const [error, setError] = useState("");
  const [chatSearch, setChatSearch] = useState("");
  const [chatSearchOpen, setChatSearchOpen] = useState(false);
  const [renamingId, setRenamingId] = useState<string | null>(null);
  const [renameDraft, setRenameDraft] = useState("");
  const chatSearchInputRef = useRef<HTMLInputElement>(null);

  const [projects, setProjects] = useState<Project[]>([]);
  const [expandedProjectId, setExpandedProjectId] = useState<string | null>(null);
  const [activeProjectId, setActiveProjectId] = useState<string | null>(null);
  const [projectFiles, setProjectFiles] = useState<ProjectFile[]>([]);
  const [projectUploading, setProjectUploading] = useState(false);
  const [projectError, setProjectError] = useState("");

  const streamsRef = useRef(new Map<string, LiveStream>());
  const activeIdRef = useRef<string | null>(null);
  const conversationsRef = useRef<Conversation[]>([]);
  const providersRef = useRef<CustomModel[]>([]);
  const selectedProviderRef = useRef("");
  const selectedModelRef = useRef("");
  const threadCacheRef = useRef(new Map<string, ChatMessage[]>());
  const refreshSeqRef = useRef(0);
  const orderSeqRef = useRef(0);
  const orderByIdRef = useRef(new Map<string, number>());

  useEffect(() => {
    activeIdRef.current = activeConversationId;
  }, [activeConversationId]);

  useEffect(() => {
    conversationsRef.current = conversations;
  }, [conversations]);

  useEffect(() => {
    providersRef.current = providers;
  }, [providers]);

  useEffect(() => {
    selectedProviderRef.current = selectedProviderId;
  }, [selectedProviderId]);

  useEffect(() => {
    selectedModelRef.current = selectedModel;
  }, [selectedModel]);

  useEffect(() => {
    if (!chatSearchOpen) return;
    chatSearchInputRef.current?.focus();
  }, [chatSearchOpen]);

  function touchOrder(id: string) {
    orderSeqRef.current = Math.max(orderSeqRef.current + 1, Date.now());
    orderByIdRef.current.set(id, orderSeqRef.current);
  }

  function ensureOrderFromUpdatedAt(id: string, updatedAt?: string) {
    if (orderByIdRef.current.has(id)) return;
    const ts = updatedAt ? Date.parse(updatedAt) : NaN;
    orderByIdRef.current.set(id, Number.isFinite(ts) ? ts : 0);
  }

  function sortBySendOrder(items: Conversation[]) {
    return [...items].sort((a, b) => {
      ensureOrderFromUpdatedAt(a.id, a.updatedAt);
      ensureOrderFromUpdatedAt(b.id, b.updatedAt);
      const ao = orderByIdRef.current.get(a.id) ?? 0;
      const bo = orderByIdRef.current.get(b.id) ?? 0;
      if (ao !== bo) return bo - ao;
      return a.id.localeCompare(b.id);
    });
  }

  function mergeConversationLists(
    local: Conversation[],
    server: Conversation[]
  ): Conversation[] {
    const map = new Map<string, Conversation>();

    for (const item of server) {
      ensureOrderFromUpdatedAt(item.id, item.updatedAt);
      map.set(item.id, item);
    }

    for (const item of local) {
      if (item.id.startsWith("pending-")) continue;
      ensureOrderFromUpdatedAt(item.id, item.updatedAt);
      const existing = map.get(item.id);
      if (!existing) {
        map.set(item.id, item);
        continue;
      }
      map.set(item.id, {
        ...existing,
        ...item,
        title:
          item.title && item.title !== "New chat"
            ? item.title
            : existing.title || item.title,
        updatedAt: item.updatedAt || existing.updatedAt,
      });
    }

    return sortBySendOrder(Array.from(map.values()));
  }

  function cacheThread(id: string | null | undefined, thread: ChatMessage[]) {
    if (!id) return;
    threadCacheRef.current.set(id, thread);
  }

  function setStreamFlag(id: string, active: boolean) {
    setStreamingById((prev) => {
      if (active) {
        if (prev[id]) return prev;
        return { ...prev, [id]: true };
      }
      if (!prev[id]) return prev;
      const next = { ...prev };
      delete next[id];
      return next;
    });
  }

  function findLiveStreamForConversation(id: string) {
    for (const stream of streamsRef.current.values()) {
      if (stream.conversationId === id) return stream;
    }
    return null;
  }

  function isConversationBusy(id: string | null | undefined) {
    if (!id || id.startsWith("pending-")) return false;
    return Boolean(findLiveStreamForConversation(id) || streamingById[id]);
  }

  function isViewingConversation(conversationId: string) {
    return activeIdRef.current === conversationId;
  }

  function appendTokenToConversation(
    conversationId: string,
    assistantLocalId: string,
    token: string
  ) {
    const prev = threadCacheRef.current.get(conversationId) ?? [];
    const next = [...prev];
    const index = next.findIndex((m) => m.id === assistantLocalId);
    if (index >= 0) {
      next[index] = {
        ...next[index],
        content: next[index].content + token,
      };
    } else {
      // Never attach tokens to a different assistant bubble.
      next.push({
        id: assistantLocalId,
        role: "assistant",
        content: token,
      });
    }
    threadCacheRef.current.set(conversationId, next);
    return next;
  }

  useEffect(() => {
    if (isReady && !user) router.replace("/login");
  }, [isReady, user, router]);

  useEffect(() => {
    if (!menuOpen) return;

    function onPointerDown(event: MouseEvent) {
      if (!menuRef.current?.contains(event.target as Node)) setMenuOpen(false);
    }

    function onKeyDown(event: KeyboardEvent) {
      if (event.key === "Escape") setMenuOpen(false);
    }

    document.addEventListener("mousedown", onPointerDown);
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.removeEventListener("mousedown", onPointerDown);
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [menuOpen]);

  const applyDefaultSelection = useCallback(
    (providerList: CustomModel[]) => {
      if (!providerList.length) {
        setSelectedProviderId("");
        setSelectedModel("");
        return;
      }

      const prefs = readModelPrefs(user?.id);
      const activeConv = conversationsRef.current.find(
        (item) => item.id === activeIdRef.current
      );
      const preferredId = [
        // Prefer this user's prefs / conversation only when provider is allowed.
        prefs?.providerId,
        activeConv?.customModelId,
        selectedProviderRef.current,
        providerList[0]?.id,
      ].find((id) => id && providerList.some((item) => item.id === id));

      const nextProvider =
        providerList.find((item) => item.id === preferredId) ?? providerList[0];

      setSelectedProviderId(nextProvider?.id ?? "");
      setSelectedModel((current) =>
        pickModelForProvider(nextProvider, [], [
          prefsModelForProvider(prefs, nextProvider?.id),
          activeConv?.customModelId &&
          nextProvider?.id &&
          activeConv.customModelId === nextProvider.id
            ? activeConv.modelName
            : "",
          current,
        ])
      );
    },
    [user?.id]
  );

  const refreshProviders = useCallback(async () => {
    try {
      const data = await listCustomModels();
      setProviders(data);
      applyDefaultSelection(data);
      if (data.length === 0 && !isAdmin) {
        setError(
          "No model is assigned to your account yet. Ask your admin to assign one from Settings → Users."
        );
      }
    } catch (err) {
      setError(
        err instanceof AuthApiError
          ? err.message
          : "Could not load models for chat"
      );
    }
  }, [applyDefaultSelection, isAdmin]);

  const refreshConversations = useCallback(async () => {
    const seq = ++refreshSeqRef.current;
    try {
      const data = await listConversations();
      if (seq !== refreshSeqRef.current) return;
      setConversations((prev) => mergeConversationLists(prev, data));
    } catch {
      // ignore
    }
  }, []);

  const refreshProjects = useCallback(async () => {
    try {
      const data = await listProjects();
      setProjects(data.filter((p) => p.name !== HIDDEN_LIBRARY_NAME));
      setProjectError("");
    } catch {
      setProjects([]);
    }
  }, []);

  const refreshProjectFiles = useCallback(async (projectId: string | null) => {
    if (!projectId) {
      setProjectFiles([]);
      return;
    }
    try {
      const detail = await getProject(projectId);
      setProjectFiles(detail.files ?? []);
    } catch {
      setProjectFiles([]);
    }
  }, []);

  useEffect(() => {
    if (!user) return;
    void refreshProviders();
    void refreshConversations();
    void refreshProjects();
  }, [user, refreshProviders, refreshConversations, refreshProjects]);

  useEffect(() => {
    void refreshProjectFiles(expandedProjectId);
  }, [expandedProjectId, refreshProjectFiles]);

  useEffect(() => {
    if (!selectedProviderId) {
      setAvailableModels([]);
      setModelsLoading(false);
      return;
    }

    let cancelled = false;
    setModelsLoading(true);
    void listProviderModels(selectedProviderId)
      .then((models) => {
        if (cancelled) return;
        setAvailableModels(models);
        const provider = providersRef.current.find(
          (item) => item.id === selectedProviderId
        );
        const prefs = readModelPrefs(user?.id);
        const activeConv = conversationsRef.current.find(
          (item) => item.id === activeIdRef.current
        );
        setSelectedModel((current) => {
          const next = pickModelForProvider(provider, models, [
            prefsModelForProvider(prefs, selectedProviderId),
            activeConv?.customModelId === selectedProviderId
              ? activeConv.modelName
              : "",
            current,
          ]);
          if (next && user?.id) {
            writeModelPrefs(
              { providerId: selectedProviderId, modelId: next },
              user.id
            );
          }
          return next;
        });
      })
      .catch(() => {
        if (cancelled) return;
        setAvailableModels([]);
        const provider = providersRef.current.find(
          (item) => item.id === selectedProviderId
        );
        const prefs = readModelPrefs(user?.id);
        const activeConv = conversationsRef.current.find(
          (item) => item.id === activeIdRef.current
        );
        setSelectedModel((current) =>
          pickModelForProvider(provider, [], [
            prefsModelForProvider(prefs, selectedProviderId),
            activeConv?.customModelId === selectedProviderId
              ? activeConv.modelName
              : "",
            current,
          ])
        );
      })
      .finally(() => {
        if (!cancelled) setModelsLoading(false);
      });

    return () => {
      cancelled = true;
    };
  }, [selectedProviderId, user?.id]);

  /** Stop only the stream for the chat currently on screen. */
  function stopGeneration() {
    const active = activeIdRef.current;
    if (!active) return;

    for (const [streamId, stream] of streamsRef.current.entries()) {
      if (stream.conversationId !== active) continue;
      stream.controller.abort();
      streamsRef.current.delete(streamId);
      setStreamFlag(active, false);
      break;
    }
  }

  function startNewChat() {
    if (activeConversationId) {
      cacheThread(activeConversationId, messages);
    }
    setActiveProjectId(null);
    setActiveConversationId(null);
    setMessages([]);
    setError("");
    applyDefaultSelection(providers);
  }

  function startProjectChat(projectId: string) {
    if (activeConversationId) {
      cacheThread(activeConversationId, messages);
    }
    setActiveProjectId(projectId);
    setActiveConversationId(null);
    setMessages([]);
    setError("");
    applyDefaultSelection(providers);
  }

  async function handleCreateProject(name: string) {
    try {
      const created = await createProject({ name });
      setProjects((prev) => [created, ...prev.filter((p) => p.id !== created.id)]);
      setExpandedProjectId(created.id);
      setProjectFiles(created.files ?? []);
      startProjectChat(created.id);
      setProjectError("");
    } catch (err) {
      const message =
        err instanceof AuthApiError
          ? err.status === 404
            ? "Projects API not found. Restart the backend."
            : err.message
          : "Could not create project";
      setProjectError(message);
      throw err instanceof Error ? err : new Error(message);
    }
  }

  function handleToggleExpand(id: string) {
    setExpandedProjectId((current) => (current === id ? null : id));
    setProjectError("");
  }

  function handleOpenProjectChat(id: string) {
    startProjectChat(id);
    setProjectError("");
  }

  async function handleDeleteProject(id: string) {
    const project = projects.find((p) => p.id === id);
    const ok = window.confirm(`Delete folder “${project?.name ?? "project"}”?`);
    if (!ok) return;
    try {
      await deleteProject(id);
      setProjects((prev) => prev.filter((p) => p.id !== id));
      if (expandedProjectId === id) {
        setExpandedProjectId(null);
        setProjectFiles([]);
      }
      if (activeProjectId === id) {
        setActiveProjectId(null);
        setActiveConversationId(null);
        setMessages([]);
      }
      setProjectError("");
    } catch (err) {
      setProjectError(
        err instanceof AuthApiError ? err.message : "Could not delete project"
      );
    }
  }

  async function handleUploadProjectFiles(files: File[]) {
    if (!expandedProjectId || files.length === 0) return;
    setProjectUploading(true);
    setProjectError("");
    try {
      await uploadProjectFiles(expandedProjectId, files);
      await refreshProjectFiles(expandedProjectId);
      await refreshProjects();
    } catch (err) {
      setProjectError(
        err instanceof AuthApiError ? err.message : "Could not upload files"
      );
    } finally {
      setProjectUploading(false);
    }
  }

  async function handleDeleteProjectFile(fileId: string) {
    if (!expandedProjectId) return;
    try {
      await deleteProjectFile(expandedProjectId, fileId);
      setProjectFiles((prev) => prev.filter((f) => f.id !== fileId));
      await refreshProjects();
      setProjectError("");
    } catch (err) {
      setProjectError(
        err instanceof AuthApiError ? err.message : "Could not remove file"
      );
    }
  }

  function upsertConversation(
    entry: Partial<Conversation> & { id: string },
    options?: { bumpOrder?: boolean }
  ) {
    if (options?.bumpOrder) {
      touchOrder(entry.id);
    } else {
      ensureOrderFromUpdatedAt(entry.id, entry.updatedAt);
    }

    setConversations((prev) => {
      const existing = prev.find((item) => item.id === entry.id);
      const merged: Conversation = {
        id: entry.id,
        title: entry.title ?? existing?.title ?? "New chat",
        customModelId:
          entry.customModelId ?? existing?.customModelId ?? selectedProviderId,
        projectId:
          entry.projectId !== undefined
            ? entry.projectId
            : existing?.projectId,
        providerName: entry.providerName ?? existing?.providerName,
        modelName: entry.modelName ?? existing?.modelName,
        createdAt: entry.createdAt ?? existing?.createdAt,
        updatedAt: entry.updatedAt || new Date().toISOString(),
        messages: entry.messages ?? existing?.messages,
      };
      return sortBySendOrder([
        merged,
        ...prev.filter((item) => item.id !== entry.id),
      ]);
    });
  }

  async function openConversation(id: string) {
    if (id === activeConversationId) return;
    if (id.startsWith("pending-")) return;

    if (activeConversationId) {
      cacheThread(activeConversationId, messages);
    }

    setError("");
    const live = findLiveStreamForConversation(id);
    const cached = threadCacheRef.current.get(id);

    try {
      if (live && cached) {
        setActiveConversationId(id);
        activeIdRef.current = id;
        setMessages(cached);
        return;
      }

      const conversation = await getConversation(id);
      setActiveConversationId(conversation.id);
      activeIdRef.current = conversation.id;

      const liveCache = threadCacheRef.current.get(id);
      const resolved =
        liveCache && liveCache.length > 0
          ? liveCache
          : cached && cached.length > (conversation.messages?.length ?? 0)
            ? cached
            : conversation.messages ?? [];

      setMessages(resolved);
      cacheThread(conversation.id, resolved);
      const allowed = providersRef.current;
      const allowedIds = new Set(allowed.map((item) => item.id));
      const provider =
        (conversation.customModelId &&
        allowedIds.has(conversation.customModelId)
          ? allowed.find((item) => item.id === conversation.customModelId)
          : null) ?? allowed[0];
      if (provider) {
        setSelectedProviderId(provider.id);
        setSelectedModel(
          pickModelForProvider(provider, availableModels, [
            conversation.customModelId === provider.id
              ? conversation.modelName
              : "",
          ])
        );
      }
      if (conversation.projectId) {
        setActiveProjectId(conversation.projectId);
      } else {
        setActiveProjectId(null);
      }
    } catch (err) {
      setError(
        err instanceof AuthApiError
          ? err.message
          : "Could not open conversation"
      );
    }
  }

  async function removeConversation(id: string) {
    const confirmed = window.confirm("Delete this chat?");
    if (!confirmed) return;

    for (const [streamId, stream] of streamsRef.current.entries()) {
      if (stream.conversationId === id) {
        stream.controller.abort();
        streamsRef.current.delete(streamId);
        setStreamFlag(id, false);
      }
    }
    threadCacheRef.current.delete(id);

    try {
      await deleteConversation(id);
      setConversations((prev) => prev.filter((item) => item.id !== id));
      if (activeConversationId === id) {
        setActiveConversationId(null);
        setMessages([]);
      }
    } catch (err) {
      setError(
        err instanceof AuthApiError
          ? err.message
          : "Could not delete conversation"
      );
    }
  }

  function resolveChatSelection(): { providerId: string; model: string } {
    const allowed = providersRef.current;
    const allowedIds = new Set(allowed.map((item) => item.id));
    const activeConv = conversationsRef.current.find(
      (item) => item.id === activeIdRef.current
    );
    const prefs = readModelPrefs(user?.id);

    // Never send a stale conversation/prefs provider id that this user cannot use.
    const providerId =
      [
        selectedProviderRef.current,
        activeConv?.customModelId,
        prefs?.providerId,
        allowed[0]?.id,
      ].find((id): id is string => Boolean(id && allowedIds.has(id))) || "";

    const provider = allowed.find((item) => item.id === providerId);
    const model = pickModelForProvider(provider, availableModels, [
      selectedModelRef.current,
      activeConv?.customModelId === providerId ? activeConv.modelName : "",
      prefsModelForProvider(prefs, providerId),
    ]);
    return { providerId, model };
  }

  function missingModelError(): string {
    if (isAdmin) {
      return "Add a custom model in Settings first";
    }
    return "No model is ready for chat yet. Ask your admin to assign a model, then refresh.";
  }

  async function handleGenerateImage(prompt: string) {
    const selection = resolveChatSelection();
    if (!selection.providerId || !selection.model) {
      setError(missingModelError());
      return;
    }
    const providerId = selection.providerId;
    const modelName = selection.model;
    if (providerId !== selectedProviderId) setSelectedProviderId(providerId);
    if (modelName !== selectedModel) setSelectedModel(modelName);
    selectedProviderRef.current = providerId;
    selectedModelRef.current = modelName;
    if (user?.id) {
      writeModelPrefs({ providerId, modelId: modelName }, user.id);
    }

    const text = prompt.trim();
    if (!text) return;

    let conversationId = activeConversationId;
    if (conversationId?.startsWith("pending-")) {
      conversationId = null;
    }
    if (isConversationBusy(conversationId)) return;

    const streamId = tempId("image");
    const userLocalId = tempId("user");
    const assistantLocalId = tempId("assistant");
    const userMessage: ChatMessage = {
      id: userLocalId,
      role: "user",
      content: text,
    };
    const assistantMessage: ChatMessage = {
      id: assistantLocalId,
      role: "assistant",
      content: "Generating image…",
    };

    if (conversationId) {
      streamsRef.current.set(streamId, {
        controller: new AbortController(),
        conversationId,
        assistantLocalId,
      });
      setStreamFlag(conversationId, true);
    }

    setError("");

    try {
      if (!conversationId) {
        const title = makeTitle(text);
        const created = await createConversation({
          customModelId: providerId,
          model: modelName,
          title,
          projectId: activeProjectId,
        });
        conversationId = created.id;
        streamsRef.current.set(streamId, {
          controller: new AbortController(),
          conversationId,
          assistantLocalId,
        });
        setStreamFlag(conversationId, true);
        touchOrder(conversationId);
        upsertConversation({
          ...created,
          title,
          projectId: activeProjectId,
          customModelId: providerId,
          modelName,
          updatedAt: new Date().toISOString(),
        });
        setActiveConversationId(created.id);
        activeIdRef.current = created.id;
        setMessages([]);
        cacheThread(created.id, []);
      }

      const nextThread = [
        ...(threadCacheRef.current.get(conversationId) ??
          (activeIdRef.current === conversationId ? messages : [])),
        userMessage,
        assistantMessage,
      ];
      cacheThread(conversationId, nextThread);
      if (activeIdRef.current === conversationId) {
        setMessages(nextThread);
      }

      const result = await generateImage({
        conversationId,
        projectId: activeProjectId,
        customModelId: providerId,
        model: modelName,
        prompt: text,
      });

      const finalThread = [
        ...(threadCacheRef.current.get(conversationId) ?? []).filter(
          (m) => m.id !== userLocalId && m.id !== assistantLocalId
        ),
        {
          id: result.userMessage.id,
          role: "user" as const,
          content: result.userMessage.content,
          attachments: result.userMessage.attachments,
          createdAt: result.userMessage.createdAt,
        },
        {
          id: result.assistantMessage.id,
          role: "assistant" as const,
          content: result.assistantMessage.content || "Here’s the generated image.",
          attachments: result.assistantMessage.attachments,
          createdAt: result.assistantMessage.createdAt,
        },
      ];
      cacheThread(conversationId, finalThread);
      if (activeIdRef.current === conversationId) {
        setMessages(finalThread);
      }
      upsertConversation({
        id: result.conversationId,
        title: result.title,
        customModelId: result.customModelId,
        modelName: result.model,
        projectId: activeProjectId,
        updatedAt: new Date().toISOString(),
      });
    } catch (err) {
      const message = friendlyApiMessage(
        err,
        "Image generation failed. Use an image-capable model (DALL·E, gpt-image, Gemini image)."
      );
      setError(message);
      if (conversationId) {
        const cleaned = (
          threadCacheRef.current.get(conversationId) ?? []
        ).filter((m) => m.id !== userLocalId && m.id !== assistantLocalId);
        cacheThread(conversationId, cleaned);
        if (activeIdRef.current === conversationId) {
          setMessages(cleaned);
        }
      }
    } finally {
      streamsRef.current.delete(streamId);
      if (conversationId) {
        setStreamFlag(conversationId, false);
      }
    }
  }

  async function handleSend(content: string, files: File[] = []) {
    const selection = resolveChatSelection();
    if (!selection.providerId || !selection.model) {
      setError(missingModelError());
      return;
    }
    const providerId = selection.providerId;
    const modelName = selection.model;
    if (providerId !== selectedProviderId) setSelectedProviderId(providerId);
    if (modelName !== selectedModel) setSelectedModel(modelName);
    selectedProviderRef.current = providerId;
    selectedModelRef.current = modelName;
    if (user?.id) {
      writeModelPrefs({ providerId, modelId: modelName }, user.id);
    }
    if (!content.trim() && files.length === 0) return;

    let conversationId = activeConversationId;
    if (conversationId?.startsWith("pending-")) {
      conversationId = null;
    }

    // Hard lock: same chat cannot send again until current stream finishes.
    if (isConversationBusy(conversationId)) return;

    let uploaded: ChatAttachment[] = [];
    if (files.length > 0) {
      try {
        uploaded = await uploadFiles(files);
      } catch (err) {
        setError(
          err instanceof AuthApiError
            ? err.message
            : "Could not upload files. Check size/type and try again."
        );
        return;
      }
    }

    const title = makeTitle(
      content.trim() || uploaded.map((f) => f.originalName).join(", ") || "New chat"
    );
    const streamId = tempId("stream");
    const userMessage: ChatMessage = {
      id: tempId("user"),
      role: "user",
      content: content.trim(),
      attachments: uploaded,
    };
    const assistantMessage: ChatMessage = {
      id: tempId("assistant"),
      role: "assistant",
      content: "",
    };

    // Reserve the chat slot synchronously before any await.
    if (conversationId) {
      streamsRef.current.set(streamId, {
        controller: new AbortController(),
        conversationId,
        assistantLocalId: assistantMessage.id,
      });
      setStreamFlag(conversationId, true);
    }

    setError("");

    try {
      if (!conversationId) {
        const created = await createConversation({
          customModelId: providerId,
          model: modelName,
          title,
          projectId: activeProjectId,
        });
        conversationId = created.id;

        if (findLiveStreamForConversation(conversationId)) {
          return;
        }

        streamsRef.current.set(streamId, {
          controller: new AbortController(),
          conversationId,
          assistantLocalId: assistantMessage.id,
        });
        setStreamFlag(conversationId, true);
        touchOrder(conversationId);

        upsertConversation({
          ...created,
          title,
          projectId: activeProjectId,
          customModelId: providerId,
          modelName,
          updatedAt: new Date().toISOString(),
        });
        setActiveConversationId(created.id);
        activeIdRef.current = created.id;
        setMessages([]);
        cacheThread(created.id, []);
      } else {
        upsertConversation(
          {
            id: conversationId,
            title,
            projectId: activeProjectId,
            customModelId: providerId,
            modelName,
            updatedAt: new Date().toISOString(),
          },
          { bumpOrder: true }
        );
      }
    } catch (err) {
      streamsRef.current.delete(streamId);
      if (conversationId) setStreamFlag(conversationId, false);
      setError(
        err instanceof AuthApiError
          ? err.message
          : "Could not create chat"
      );
      return;
    }

    const activeConversation = conversationId;
    const live = streamsRef.current.get(streamId);
    if (!live) return;
    const controller = live.controller;

    const startingThread =
      threadCacheRef.current.get(activeConversation) ??
      (activeIdRef.current === activeConversation ? messages : []);

    const nextThread = [...startingThread, userMessage, assistantMessage];
    cacheThread(activeConversation, nextThread);
    if (isViewingConversation(activeConversation)) {
      setMessages(nextThread);
    }

    let completed = false;
    let receivedTokens = false;
    let streamErrorMessage = "";

    try {
      await streamChat(
        {
          conversationId: activeConversation,
          projectId: activeProjectId,
          customModelId: providerId,
          model: modelName,
          content: content.trim(),
          attachmentIds: uploaded.map((file) => file.id),
        },
        {
          onMeta: (meta) => {
            if (meta.conversationId !== activeConversation) return;

            // Update title/metadata only — do not reshuffle sidebar order.
            upsertConversation({
              id: meta.conversationId,
              title: meta.title || title,
              projectId: activeProjectId,
              customModelId: meta.customModelId,
              modelName: meta.model,
              updatedAt: new Date().toISOString(),
            });

            const cached = threadCacheRef.current.get(activeConversation) ?? [];
            const patched = cached.map((message) =>
              message.id === userMessage.id
                ? { ...message, id: meta.userMessageId, attachments: uploaded }
                : message
            );
            cacheThread(activeConversation, patched);
            if (isViewingConversation(activeConversation)) {
              setMessages(patched);
            }
          },
          onToken: (token) => {
            receivedTokens = true;
            const live = streamsRef.current.get(streamId);
            if (!live || live.conversationId !== activeConversation) return;
            const next = appendTokenToConversation(
              activeConversation,
              live.assistantLocalId,
              token
            );
            if (isViewingConversation(activeConversation)) {
              setMessages(next);
            }
          },
          onDone: (done) => {
            completed = true;
            if (done.conversationId !== activeConversation) return;

            upsertConversation({
              id: done.conversationId,
              title,
              customModelId: providerId,
              modelName,
              updatedAt: new Date().toISOString(),
            });

            const cached = threadCacheRef.current.get(activeConversation) ?? [];
            let finalized = cached;
            const assistantIdx = finalized.findIndex(
              (m) => m.id === assistantMessage.id
            );
            if (assistantIdx >= 0) {
              finalized = finalized.map((message, index) =>
                index === assistantIdx
                  ? {
                      ...message,
                      id: done.assistantMessageId,
                      content: done.content || message.content,
                    }
                  : message
              );
            } else {
              finalized = [
                ...finalized,
                {
                  id: done.assistantMessageId,
                  role: "assistant" as const,
                  content: done.content || "",
                },
              ];
            }
            cacheThread(activeConversation, finalized);
            if (isViewingConversation(activeConversation)) {
              setError("");
              setMessages(finalized);
            }
          },
          onError: (message) => {
            // If model already streamed content, ignore late persistence/network errors.
            if (receivedTokens) return;
            streamErrorMessage = normalizeChatError(message);
            if (!completed && isViewingConversation(activeConversation)) {
              setError(streamErrorMessage);
            }
          },
        },
        controller.signal
      );

      // Stream ended after tokens but without done (network cut) — keep reply, no hard fail.
      if (!completed && receivedTokens && isViewingConversation(activeConversation)) {
        completed = true;
        setError("");
      }
    } catch (err) {
      if ((err as Error).name === "AbortError") {
        return;
      }
      if (receivedTokens) {
        if (isViewingConversation(activeConversation)) setError("");
        return;
      }
      if (!completed && isViewingConversation(activeConversation)) {
        const message = normalizeChatError(
          streamErrorMessage ||
            friendlyApiMessage(
              err,
              "Chat failed. Check your model API and try again."
            )
        );
        setError(message);
        setMessages((prev) => {
          const last = prev[prev.length - 1];
          if (last?.role === "assistant" && !last.content) return prev.slice(0, -1);
          return prev;
        });
      }
    } finally {
      streamsRef.current.delete(streamId);
      setStreamFlag(activeConversation, false);
      void refreshConversations();
    }
  }

  async function handleRegenerate(assistantMessageId: string) {
    const selection = resolveChatSelection();
    if (!selection.providerId || !selection.model) {
      setError(missingModelError());
      return;
    }
    const providerId = selection.providerId;
    const modelName = selection.model;
    selectedProviderRef.current = providerId;
    selectedModelRef.current = modelName;
    if (providerId !== selectedProviderId) setSelectedProviderId(providerId);
    if (modelName !== selectedModel) setSelectedModel(modelName);

    const conversationId = activeConversationId;
    if (!conversationId || conversationId.startsWith("pending-")) return;
    if (isConversationBusy(conversationId)) return;

    const cached =
      threadCacheRef.current.get(conversationId) ??
      (isViewingConversation(conversationId) ? messages : []);
    const targetIndex = cached.findIndex(
      (m) => m.id === assistantMessageId && m.role === "assistant"
    );
    if (targetIndex < 0) return;

    const streamId = tempId("regen");
    const assistantLocalId = tempId("assistant");
    const truncated = [
      ...cached.slice(0, targetIndex),
      { id: assistantLocalId, role: "assistant" as const, content: "" },
    ];

    streamsRef.current.set(streamId, {
      controller: new AbortController(),
      conversationId,
      assistantLocalId,
    });
    setStreamFlag(conversationId, true);
    setError("");
    cacheThread(conversationId, truncated);
    if (isViewingConversation(conversationId)) {
      setMessages(truncated);
    }

    const controller = streamsRef.current.get(streamId)?.controller;
    if (!controller) return;

    let completed = false;
    let receivedTokens = false;
    let streamErrorMessage = "";

    try {
      await regenerateChat(
        {
          conversationId,
          customModelId: providerId,
          model: modelName,
          assistantMessageId,
        },
        {
          onToken: (token) => {
            receivedTokens = true;
            const live = streamsRef.current.get(streamId);
            if (!live || live.conversationId !== conversationId) return;
            const next = appendTokenToConversation(
              conversationId,
              live.assistantLocalId,
              token
            );
            if (isViewingConversation(conversationId)) {
              setMessages(next);
            }
          },
          onDone: (done) => {
            completed = true;
            if (done.conversationId !== conversationId) return;
            upsertConversation({
              id: done.conversationId,
              customModelId: providerId,
              modelName,
              updatedAt: new Date().toISOString(),
            });
            const thread = threadCacheRef.current.get(conversationId) ?? [];
            const finalized = thread.map((message) =>
              message.id === assistantLocalId
                ? {
                    ...message,
                    id: done.assistantMessageId,
                    content: done.content || message.content,
                  }
                : message
            );
            cacheThread(conversationId, finalized);
            if (isViewingConversation(conversationId)) {
              setError("");
              setMessages(finalized);
            }
          },
          onError: (message) => {
            if (receivedTokens) return;
            streamErrorMessage = normalizeChatError(message);
            if (!completed && isViewingConversation(conversationId)) {
              setError(streamErrorMessage);
            }
          },
        },
        controller.signal
      );

      if (!completed && receivedTokens && isViewingConversation(conversationId)) {
        completed = true;
        setError("");
      }
    } catch (err) {
      if ((err as Error).name === "AbortError") {
        return;
      }
      if (receivedTokens) {
        if (isViewingConversation(conversationId)) setError("");
        return;
      }
      if (!completed && isViewingConversation(conversationId)) {
        setError(
          normalizeChatError(
            streamErrorMessage ||
              friendlyApiMessage(
                err,
                "Could not regenerate reply. Please try again."
              )
          )
        );
      }
    } finally {
      streamsRef.current.delete(streamId);
      setStreamFlag(conversationId, false);
      void refreshConversations();
    }
  }

  async function handleEditResend(userMessageId: string, content: string) {
    const selection = resolveChatSelection();
    if (!selection.providerId || !selection.model) {
      setError(missingModelError());
      return;
    }
    const providerId = selection.providerId;
    const modelName = selection.model;
    selectedProviderRef.current = providerId;
    selectedModelRef.current = modelName;
    if (providerId !== selectedProviderId) setSelectedProviderId(providerId);
    if (modelName !== selectedModel) setSelectedModel(modelName);

    const conversationId = activeConversationId;
    if (!conversationId || conversationId.startsWith("pending-")) return;
    if (isConversationBusy(conversationId)) return;

    const nextContent = content.trim();
    if (!nextContent) {
      setError("Message cannot be empty");
      return;
    }

    const cached =
      threadCacheRef.current.get(conversationId) ??
      (isViewingConversation(conversationId) ? messages : []);
    const targetIndex = cached.findIndex(
      (m) => m.id === userMessageId && m.role === "user"
    );
    if (targetIndex < 0) return;

    const streamId = tempId("edit");
    const assistantLocalId = tempId("assistant");
    const truncated = [
      ...cached.slice(0, targetIndex),
      { ...cached[targetIndex], content: nextContent },
      { id: assistantLocalId, role: "assistant" as const, content: "" },
    ];

    streamsRef.current.set(streamId, {
      controller: new AbortController(),
      conversationId,
      assistantLocalId,
    });
    setStreamFlag(conversationId, true);
    setError("");
    cacheThread(conversationId, truncated);
    if (isViewingConversation(conversationId)) {
      setMessages(truncated);
    }

    const controller = streamsRef.current.get(streamId)?.controller;
    if (!controller) return;

    let completed = false;
    let receivedTokens = false;
    let streamErrorMessage = "";

    try {
      await editResendChat(
        {
          conversationId,
          customModelId: providerId,
          model: modelName,
          userMessageId,
          content: nextContent,
        },
        {
          onMeta: (meta) => {
            if (meta.conversationId !== conversationId) return;
            upsertConversation({
              id: meta.conversationId,
              title: meta.title,
              customModelId: meta.customModelId,
              modelName: meta.model,
              updatedAt: new Date().toISOString(),
            });
            const thread = threadCacheRef.current.get(conversationId) ?? [];
            const patched = thread.map((message) =>
              message.id === userMessageId
                ? { ...message, id: meta.userMessageId, content: nextContent }
                : message
            );
            cacheThread(conversationId, patched);
            if (isViewingConversation(conversationId)) {
              setMessages(patched);
            }
          },
          onToken: (token) => {
            receivedTokens = true;
            const live = streamsRef.current.get(streamId);
            if (!live || live.conversationId !== conversationId) return;
            const next = appendTokenToConversation(
              conversationId,
              live.assistantLocalId,
              token
            );
            if (isViewingConversation(conversationId)) {
              setMessages(next);
            }
          },
          onDone: (done) => {
            completed = true;
            if (done.conversationId !== conversationId) return;
            upsertConversation({
              id: done.conversationId,
              customModelId: providerId,
              modelName,
              updatedAt: new Date().toISOString(),
            });
            const thread = threadCacheRef.current.get(conversationId) ?? [];
            const finalized = thread.map((message) =>
              message.id === assistantLocalId
                ? {
                    ...message,
                    id: done.assistantMessageId,
                    content: done.content || message.content,
                  }
                : message
            );
            cacheThread(conversationId, finalized);
            if (isViewingConversation(conversationId)) {
              setError("");
              setMessages(finalized);
            }
          },
          onError: (message) => {
            if (receivedTokens) return;
            streamErrorMessage = normalizeChatError(message);
            if (!completed && isViewingConversation(conversationId)) {
              setError(streamErrorMessage);
            }
          },
        },
        controller.signal
      );

      if (!completed && receivedTokens && isViewingConversation(conversationId)) {
        completed = true;
        setError("");
      }
    } catch (err) {
      if ((err as Error).name === "AbortError") {
        return;
      }
      if (receivedTokens) {
        if (isViewingConversation(conversationId)) setError("");
        return;
      }
      if (!completed && isViewingConversation(conversationId)) {
        setError(
          normalizeChatError(
            streamErrorMessage ||
              friendlyApiMessage(
                err,
                "Could not edit and resend. Please try again."
              )
          )
        );
        setMessages((prev) => {
          const last = prev[prev.length - 1];
          if (last?.role === "assistant" && !last.content) return prev.slice(0, -1);
          return prev;
        });
      }
    } finally {
      streamsRef.current.delete(streamId);
      setStreamFlag(conversationId, false);
      void refreshConversations();
    }
  }

  function handleRetryLast() {
    const thread =
      (activeConversationId
        ? threadCacheRef.current.get(activeConversationId)
        : null) ?? messages;
    const lastUser = [...thread].reverse().find((m) => m.role === "user");
    if (!lastUser?.content?.trim()) {
      setError("Nothing to retry. Send a message first.");
      return;
    }
    if (isLocalMessageId(lastUser.id)) {
      void handleSend(lastUser.content, []);
      return;
    }
    void handleEditResend(lastUser.id, lastUser.content);
  }

  async function handleExportChat(mode: "download" | "copy") {
    const conversationId = activeConversationId;
    if (!conversationId || conversationId.startsWith("pending-")) {
      setError("Open a chat with messages before exporting");
      return;
    }
    const title =
      conversations.find((c) => c.id === conversationId)?.title || "Chat";
    const thread =
      threadCacheRef.current.get(conversationId) ??
      (isViewingConversation(conversationId) ? messages : []);
    if (thread.length === 0) {
      setError("This chat has no messages to export");
      return;
    }

    try {
      let markdown = "";
      try {
        markdown = await exportConversationMarkdown(conversationId);
      } catch {
        markdown = buildChatMarkdown(title, thread, selectedModel);
      }

      if (mode === "copy") {
        if (!navigator.clipboard?.writeText) {
          throw new Error("Clipboard unavailable");
        }
        await navigator.clipboard.writeText(markdown);
        setError("");
        return;
      }

      const safeName = title
        .replace(/[^\w\- ]+/g, "")
        .trim()
        .replace(/\s+/g, "-")
        .slice(0, 48);
      downloadMarkdownFile(safeName || "chat", markdown);
      setError("");
    } catch (err) {
      setError(friendlyApiMessage(err, "Could not export chat"));
    }
  }

  async function commitRename(id: string) {
    const title = renameDraft.trim();
    setRenamingId(null);
    if (!title) return;

    const previous = conversations.find((c) => c.id === id)?.title;
    if (previous === title) return;

    upsertConversation({
      id,
      title,
      updatedAt: new Date().toISOString(),
    });

    try {
      const updated = await renameConversation(id, title);
      upsertConversation(updated);
    } catch (err) {
      if (previous) {
        upsertConversation({ id, title: previous });
      }
      setError(friendlyApiMessage(err, "Could not rename chat"));
    }
  }

  function beginRename(conversation: Conversation) {
    setRenamingId(conversation.id);
    setRenameDraft(conversation.title || "New chat");
  }

  if (!isReady || !user) {
    return (
      <div className="chat-loading">
        <p>Loading…</p>
      </div>
    );
  }

  const firstName = getFirstName(user.fullName);
  const initial = getInitial(user.fullName);
  const chatProject = projects.find((p) => p.id === activeProjectId) ?? null;
  const searchNeedle = chatSearch.trim().toLowerCase();
  const sidebarChats = conversations.filter((c) => {
    const inScope = activeProjectId
      ? c.projectId === activeProjectId
      : !c.projectId;
    if (!inScope) return false;
    if (!searchNeedle) return true;
    return (c.title || "New chat").toLowerCase().includes(searchNeedle);
  });

  function handleSignOut() {
    setMenuOpen(false);
    for (const [streamId, stream] of streamsRef.current.entries()) {
      stream.controller.abort();
      streamsRef.current.delete(streamId);
    }
    setStreamingById({});
    logout();
    router.replace("/login");
  }

  function openSettings() {
    if (!canShowSettings) return;
    setMenuOpen(false);
    setSettingsOpen(true);
  }

  return (
    <div className="chat-app">
      <aside className="chat-sidebar" aria-label="Sidebar">
        <div className="chat-sidebar-top">
          <div className="chat-brand">
            <span className="chat-brand-mark" aria-hidden="true" />
            <span className="chat-brand-name">LLM Agent</span>
          </div>
          <button type="button" className="btn-new-chat" onClick={startNewChat}>
            <PlusIcon />
            New chat
          </button>
        </div>

        <ProjectsSection
          projects={projects}
          expandedProjectId={expandedProjectId}
          chatProjectId={activeProjectId}
          files={projectFiles}
          uploading={projectUploading}
          error={projectError}
          onCreateProject={handleCreateProject}
          onToggleExpand={handleToggleExpand}
          onOpenProjectChat={handleOpenProjectChat}
          onDeleteProject={(id) => void handleDeleteProject(id)}
          onUploadFiles={(files) => void handleUploadProjectFiles(files)}
          onDeleteFile={(fileId) => void handleDeleteProjectFile(fileId)}
        />

        <div className="chat-history" aria-label="Chat history">
          <div className="chat-history-head">
            <p className="chat-history-label">
              {chatProject ? `${chatProject.name} chats` : "Chats"}
            </p>
            <button
              type="button"
              className={`chat-history-search-btn ${chatSearchOpen ? "is-active" : ""}`}
              aria-label={chatSearchOpen ? "Close search" : "Search chats"}
              aria-expanded={chatSearchOpen}
              onClick={() => {
                setChatSearchOpen((open) => {
                  if (open) {
                    setChatSearch("");
                    return false;
                  }
                  return true;
                });
              }}
            >
              <SearchIcon />
            </button>
          </div>
          {chatSearchOpen ? (
            <label className="chat-search">
              <span className="sr-only">Search chats</span>
              <input
                ref={chatSearchInputRef}
                type="search"
                value={chatSearch}
                onChange={(event) => setChatSearch(event.target.value)}
                onKeyDown={(event) => {
                  if (event.key === "Escape") {
                    setChatSearch("");
                    setChatSearchOpen(false);
                  }
                }}
                placeholder="Search chats"
                autoComplete="off"
              />
            </label>
          ) : null}
          {sidebarChats.length === 0 ? (
            <p className="chat-history-empty">
              {searchNeedle
                ? "No chats match your search"
                : chatProject
                  ? "Ask anything about this project’s files"
                  : "Your chats will appear here"}
            </p>
          ) : (
            sidebarChats.map((conversation) => (
              <div
                key={conversation.id}
                className={`chat-history-item ${
                  activeConversationId === conversation.id ? "is-active" : ""
                }`}
              >
                {renamingId === conversation.id ? (
                  <form
                    className="chat-history-rename"
                    onSubmit={(event) => {
                      event.preventDefault();
                      void commitRename(conversation.id);
                    }}
                  >
                    <input
                      autoFocus
                      value={renameDraft}
                      onChange={(event) => setRenameDraft(event.target.value)}
                      onBlur={() => void commitRename(conversation.id)}
                      onKeyDown={(event) => {
                        if (event.key === "Escape") {
                          event.preventDefault();
                          setRenamingId(null);
                        }
                      }}
                      aria-label="Rename chat"
                    />
                  </form>
                ) : (
                  <button
                    type="button"
                    className="chat-history-open"
                    onClick={() => void openConversation(conversation.id)}
                    title={conversation.title || "New chat"}
                  >
                    <ChatBubbleIcon />
                    <span>{conversation.title || "New chat"}</span>
                  </button>
                )}
                <div className="chat-history-actions">
                  <button
                    type="button"
                    className="chat-history-action"
                    aria-label="Rename chat"
                    onClick={() => beginRename(conversation)}
                  >
                    <RenameIcon />
                  </button>
                  <button
                    type="button"
                    className="chat-history-action chat-history-delete"
                    aria-label="Delete chat"
                    onClick={() => void removeConversation(conversation.id)}
                  >
                    <TrashIcon />
                  </button>
                </div>
              </div>
            ))
          )}
        </div>

        <div className="chat-sidebar-footer" ref={menuRef}>
          {menuOpen && hasMenuActions ? (
            <div className="user-menu" role="menu" aria-label="Account menu">
              <div className="user-menu-header">
                <span className="user-avatar user-avatar-sm" aria-hidden="true">
                  {initial}
                </span>
                <span className="user-menu-name">{firstName}</span>
                {isAdmin ? <span className="user-role-pill">Admin</span> : null}
              </div>
              {canShowSettings ? (
                <button
                  type="button"
                  className="user-menu-item"
                  role="menuitem"
                  onClick={openSettings}
                >
                  <SettingsIcon />
                  <span>Settings</span>
                </button>
              ) : null}
              {canShowDarkMode ? (
                <button
                  type="button"
                  className="user-menu-item"
                  role="menuitem"
                  onClick={toggleTheme}
                  aria-label={theme === "dark" ? "Switch to light mode" : "Switch to dark mode"}
                >
                  {theme === "dark" ? <SunIcon /> : <MoonIcon />}
                  <span>{theme === "dark" ? "Light mode" : "Dark mode"}</span>
                </button>
              ) : null}
              {canShowLogout ? (
                <button
                  type="button"
                  className="user-menu-item"
                  role="menuitem"
                  onClick={handleSignOut}
                >
                  <SignOutIcon />
                  <span>Sign out</span>
                </button>
              ) : null}
            </div>
          ) : null}

          <button
            type="button"
            className={`user-trigger ${menuOpen ? "is-open" : ""}`}
            aria-haspopup={hasMenuActions ? "menu" : undefined}
            aria-expanded={hasMenuActions ? menuOpen : undefined}
            onClick={() => {
              if (!hasMenuActions) return;
              setMenuOpen((open) => !open);
            }}
            disabled={!hasMenuActions}
          >
            <span className="user-avatar-wrap">
              <span className="user-avatar" aria-hidden="true">
                {initial}
              </span>
              <span className="user-status" aria-hidden="true" />
            </span>
            <span className="user-trigger-name">{firstName}</span>
          </button>
        </div>
      </aside>

      <ChatMain
        messages={messages}
        streaming={Boolean(
          activeConversationId && streamingById[activeConversationId]
        )}
        error={error}
        providers={providers}
        selectedProviderId={selectedProviderId}
        selectedModel={selectedModel}
        onSend={(content, files) => void handleSend(content, files)}
        onGenerateImage={(prompt) => void handleGenerateImage(prompt)}
        onStop={stopGeneration}
        onRegenerate={(id) => void handleRegenerate(id)}
        onEditResend={(id, content) => void handleEditResend(id, content)}
        onRetry={handleRetryLast}
        onDismissError={() => setError("")}
        onExportChat={(mode) => handleExportChat(mode)}
        onOpenSettings={openSettings}
        canOpenSettings={canShowSettings}
        disabled={!user}
        projectName={chatProject?.name ?? null}
        projectFileCount={
          chatProject
            ? expandedProjectId === chatProject.id
              ? projectFiles.length
              : chatProject.fileCount ?? 0
            : 0
        }
        conversationId={activeConversationId}
        conversationTitle={
          conversations.find((c) => c.id === activeConversationId)?.title ||
          "Chat"
        }
      />

      {settingsOpen && canShowSettings ? (
        <SettingsModal
          onClose={() => {
            setSettingsOpen(false);
            void refreshProviders();
          }}
          onDefaultModelChanged={() => {
            void refreshProviders();
          }}
        />
      ) : null}
    </div>
  );
}

function PlusIcon() {
  return (
    <svg width="16" height="16" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path d="M12 5v14M5 12h14" stroke="currentColor" strokeWidth="2" strokeLinecap="round" />
    </svg>
  );
}

function RenameIcon() {
  return (
    <svg width="14" height="14" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="M12 20h9M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4L16.5 3.5z"
        stroke="currentColor"
        strokeWidth="1.8"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  );
}

function SearchIcon() {
  return (
    <svg width="14" height="14" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <circle cx="11" cy="11" r="6.5" stroke="currentColor" strokeWidth="1.8" />
      <path
        d="M16.2 16.2 20 20"
        stroke="currentColor"
        strokeWidth="1.8"
        strokeLinecap="round"
      />
    </svg>
  );
}

function ChatBubbleIcon() {
  return (
    <svg width="14" height="14" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="M7 17.5 4 20V7a3 3 0 0 1 3-3h10a3 3 0 0 1 3 3v7.5a3 3 0 0 1-3 3H7Z"
        stroke="currentColor"
        strokeWidth="1.7"
        strokeLinejoin="round"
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

function SettingsIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="M12 15.5a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7Z"
        stroke="currentColor"
        strokeWidth="1.7"
      />
      <path
        d="M19.4 13.5a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V19a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H5a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H10a1.7 1.7 0 0 0 1-1.5V5a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V10c.1.7.7 1.2 1.5 1.3H19a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1.2Z"
        stroke="currentColor"
        strokeWidth="1.7"
        strokeLinejoin="round"
      />
    </svg>
  );
}

function MoonIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="M21 14.5A8.5 8.5 0 0 1 9.5 3a7 7 0 1 0 11.5 11.5Z"
        stroke="currentColor"
        strokeWidth="1.7"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  );
}

function SunIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <circle cx="12" cy="12" r="4" stroke="currentColor" strokeWidth="1.7" />
      <path
        d="M12 2.5v2M12 19.5v2M2.5 12h2M19.5 12h2M5 5l1.4 1.4M17.6 17.6 19 19M19 5l-1.4 1.4M6.4 17.6 5 19"
        stroke="currentColor"
        strokeWidth="1.7"
        strokeLinecap="round"
      />
    </svg>
  );
}

function SignOutIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="M10 7V6a2 2 0 0 1 2-2h7a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-7a2 2 0 0 1-2-2v-1"
        stroke="currentColor"
        strokeWidth="1.7"
        strokeLinecap="round"
      />
      <path
        d="M15 12H3m0 0 3-3m-3 3 3 3"
        stroke="currentColor"
        strokeWidth="1.7"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  );
}
