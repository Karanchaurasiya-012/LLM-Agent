import type {
  AdminCreateUserInput,
  AdminUpdateUserInput,
  ApiError,
  AuthResponse,
  UiPermissions,
  User,
  UserRole,
} from "@/types/auth";
import { normalizeUser } from "@/types/auth";
import type { ChatMessage, Conversation, ProviderModel } from "@/types/chat";
import type { MemoryProfile } from "@/types/memory";
import type { CustomModel, CustomModelInput } from "@/types/models";

const API_URL = process.env.NEXT_PUBLIC_API_URL ?? "http://localhost:8080";

const TOKEN_KEY = "llm_agent_access_token";
const USER_KEY = "llm_agent_user";

export function getStoredToken(): string | null {
  if (typeof window === "undefined") return null;
  return localStorage.getItem(TOKEN_KEY);
}

export function getStoredUser(): User | null {
  if (typeof window === "undefined") return null;
  const raw = localStorage.getItem(USER_KEY);
  if (!raw) return null;
  try {
    return normalizeUser(JSON.parse(raw) as Partial<User>);
  } catch {
    return null;
  }
}

export function persistAuth(response: AuthResponse): void {
  const user = normalizeUser(response.user);
  localStorage.setItem(TOKEN_KEY, response.accessToken);
  if (user) localStorage.setItem(USER_KEY, JSON.stringify(user));
}

export function persistUser(user: User): void {
  const next = normalizeUser(user);
  if (next) localStorage.setItem(USER_KEY, JSON.stringify(next));
}

export function clearAuth(): void {
  localStorage.removeItem(TOKEN_KEY);
  localStorage.removeItem(USER_KEY);
}

export class AuthApiError extends Error {
  status: number;
  fieldErrors?: Record<string, string>;

  constructor(payload: ApiError) {
    super(payload.message || "Request failed");
    this.name = "AuthApiError";
    this.status = payload.status;
    this.fieldErrors = payload.fieldErrors;
  }
}

async function parseError(res: Response): Promise<AuthApiError> {
  const fallback429 =
    "Too many requests. Please wait a minute and try again.";
  try {
    const data = (await res.json()) as ApiError;
    const status = data.status ?? res.status;
    const message =
      status === 429
        ? data.message || fallback429
        : data.message ?? "Something went wrong";
    return new AuthApiError({
      status,
      error: data.error ?? res.statusText,
      message,
      fieldErrors: data.fieldErrors,
    });
  } catch {
    if (res.status === 429) {
      return new AuthApiError({
        status: 429,
        error: res.statusText,
        message: fallback429,
      });
    }
    if (res.status === 404) {
      return new AuthApiError({
        status: 404,
        error: res.statusText,
        message:
          "Model not available for this account. Ask your admin to assign a model, then try a new chat.",
      });
    }
    if (res.status >= 500) {
      return new AuthApiError({
        status: res.status,
        error: res.statusText,
        message: "Server error while chatting. Please try again.",
      });
    }
    return new AuthApiError({
      status: res.status,
      error: res.statusText,
      message:
        res.status === 0
          ? "Unable to reach the server. Please try again."
          : `Request failed (${res.status}). Please try again.`,
    });
  }
}

export function friendlyApiMessage(err: unknown, fallback: string): string {
  if (err instanceof AuthApiError) {
    if (err.status === 429) {
      return err.message || "Too many requests. Please wait a minute and try again.";
    }
    return normalizeChatError(err.message || fallback);
  }
  if (err instanceof TypeError) {
    return "Cannot reach the server. Make sure the backend is running and try again.";
  }
  return normalizeChatError(fallback);
}

/** Map raw provider/network errors to a clearer chat UI message. */
export function normalizeChatError(message: string): string {
  const raw = (message || "").trim();
  if (!raw) return "Something went wrong. Please try again.";
  const lower = raw.toLowerCase();
  if (
    lower.includes("429") ||
    lower.includes("too many requests") ||
    lower.includes("rate limit")
  ) {
    return "Too many requests. Please wait a minute and try again.";
  }
  if (
    lower.includes("timeout") ||
    lower.includes("timed out") ||
    lower.includes("connection reset") ||
    lower.includes("connection refused") ||
    lower.includes("unreachable") ||
    lower.includes("could not reach") ||
    lower.includes("failed to connect") ||
    lower.includes("503") ||
    lower.includes("502") ||
    lower.includes("504") ||
    lower.includes("service unavailable") ||
    lower.includes("model api") ||
    lower.includes("is the server running")
  ) {
    return "Model looks down or unreachable. Check your provider/API and try again.";
  }
  return raw;
}

function authHeaders(token: string): HeadersInit {
  return {
    "Content-Type": "application/json",
    Accept: "application/json",
    Authorization: `Bearer ${token}`,
  };
}

function requireToken(): string {
  const token = getStoredToken();
  if (!token) {
    throw new AuthApiError({
      status: 401,
      error: "Unauthorized",
      message: "Please sign in again",
    });
  }
  return token;
}

export async function loginRequest(body: {
  email: string;
  password: string;
  loginAs: UserRole;
}): Promise<AuthResponse> {
  const res = await fetch(`${API_URL}/api/auth/login`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Accept: "application/json" },
    body: JSON.stringify(body),
  });

  if (!res.ok) throw await parseError(res);
  const data = (await res.json()) as AuthResponse;
  return { ...data, user: normalizeUser(data.user)! };
}

export async function listAdminUsers(): Promise<User[]> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/admin/users`, {
    method: "GET",
    headers: authHeaders(token),
  });
  if (!res.ok) throw await parseError(res);
  const data = (await res.json()) as User[];
  return data.map((item) => normalizeUser(item)!).filter(Boolean);
}

export async function createAdminUser(
  body: AdminCreateUserInput
): Promise<User> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/admin/users`, {
    method: "POST",
    headers: authHeaders(token),
    body: JSON.stringify(body),
  });
  if (!res.ok) throw await parseError(res);
  return normalizeUser((await res.json()) as User)!;
}

export async function updateAdminUser(
  id: string,
  body: AdminUpdateUserInput
): Promise<User> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/admin/users/${id}`, {
    method: "PUT",
    headers: authHeaders(token),
    body: JSON.stringify(body),
  });
  if (!res.ok) throw await parseError(res);
  return normalizeUser((await res.json()) as User)!;
}

export async function deleteAdminUser(id: string): Promise<void> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/admin/users/${id}`, {
    method: "DELETE",
    headers: authHeaders(token),
  });
  if (!res.ok) throw await parseError(res);
}

export type InviteLink = {
  id: string;
  token: string;
  joinPath: string;
  enabled: boolean;
  useCount: number;
  allowedCustomModelIds: string[];
  uiPermissions: UiPermissions;
  createdAt?: string;
  expiresAt?: string | null;
};

export type InvitePreview = {
  token: string;
  adminName?: string;
  valid: boolean;
  message: string;
};

export type UsageUserRow = {
  userId: string;
  fullName: string;
  email: string;
  role: UserRole;
  todayTokens: number;
  monthTokens: number;
  todayRequests: number;
  monthRequests: number;
  todayPromptTokens: number;
  todayCompletionTokens: number;
  monthPromptTokens: number;
  monthCompletionTokens: number;
};

export type UsageSummary = {
  today: string;
  month: string;
  todayTokens: number;
  monthTokens: number;
  todayRequests: number;
  monthRequests: number;
  users: UsageUserRow[];
};

export async function listInviteLinks(): Promise<InviteLink[]> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/admin/invites`, {
    method: "GET",
    headers: authHeaders(token),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as InviteLink[];
}

export async function createInviteLink(body?: {
  uiPermissions?: UiPermissions;
  allowedCustomModelIds?: string[];
}): Promise<InviteLink> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/admin/invites`, {
    method: "POST",
    headers: authHeaders(token),
    body: JSON.stringify(body ?? {}),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as InviteLink;
}

export async function revokeInviteLink(id: string): Promise<InviteLink> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/admin/invites/${id}`, {
    method: "DELETE",
    headers: authHeaders(token),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as InviteLink;
}

export async function getInvitePreview(token: string): Promise<InvitePreview> {
  const res = await fetch(`${API_URL}/api/invites/${encodeURIComponent(token)}`, {
    method: "GET",
    headers: { Accept: "application/json" },
    cache: "no-store",
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as InvitePreview;
}

export async function joinInvite(
  inviteToken: string,
  body: {
    fullName: string;
    email: string;
    password: string;
    confirmPassword: string;
  }
): Promise<AuthResponse> {
  const res = await fetch(
    `${API_URL}/api/invites/${encodeURIComponent(inviteToken)}/join`,
    {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Accept: "application/json",
      },
      body: JSON.stringify(body),
    }
  );
  if (!res.ok) throw await parseError(res);
  const data = (await res.json()) as AuthResponse;
  return { ...data, user: normalizeUser(data.user)! };
}

export async function getAdminUsage(): Promise<UsageSummary> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/admin/usage`, {
    method: "GET",
    headers: authHeaders(token),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as UsageSummary;
}

export type AuthConfig = {
  signupEnabled: boolean;
};

export async function getAuthConfig(): Promise<AuthConfig> {
  const res = await fetch(`${API_URL}/api/auth/config`, {
    method: "GET",
    headers: { Accept: "application/json" },
    cache: "no-store",
  });
  if (!res.ok) throw await parseError(res);
  const data = (await res.json()) as AuthConfig;
  return {
    signupEnabled: Boolean(data.signupEnabled),
  };
}

export async function signupRequest(body: {
  fullName: string;
  email: string;
  password: string;
  confirmPassword: string;
}): Promise<AuthResponse> {
  const res = await fetch(`${API_URL}/api/auth/signup`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Accept: "application/json" },
    body: JSON.stringify(body),
  });

  if (!res.ok) throw await parseError(res);
  const data = (await res.json()) as AuthResponse;
  return { ...data, user: normalizeUser(data.user)! };
}

export async function meRequest(token: string): Promise<User> {
  const res = await fetch(`${API_URL}/api/auth/me`, {
    method: "GET",
    headers: {
      Accept: "application/json",
      Authorization: `Bearer ${token}`,
    },
  });

  if (!res.ok) throw await parseError(res);
  return normalizeUser((await res.json()) as User)!;
}

export async function listCustomModels(): Promise<CustomModel[]> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/models`, {
    method: "GET",
    headers: authHeaders(token),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as CustomModel[];
}

export async function createCustomModel(
  body: CustomModelInput
): Promise<CustomModel> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/models`, {
    method: "POST",
    headers: authHeaders(token),
    body: JSON.stringify(body),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as CustomModel;
}

export async function updateCustomModel(
  id: string,
  body: CustomModelInput
): Promise<CustomModel> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/models/${id}`, {
    method: "PUT",
    headers: authHeaders(token),
    body: JSON.stringify(body),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as CustomModel;
}

export async function deleteCustomModel(id: string): Promise<void> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/models/${id}`, {
    method: "DELETE",
    headers: authHeaders(token),
  });
  if (!res.ok) throw await parseError(res);
}

export async function getMemoryProfile(): Promise<MemoryProfile> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/memory`, {
    method: "GET",
    headers: authHeaders(token),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as MemoryProfile;
}

export async function setMemoryEnabled(enabled: boolean): Promise<MemoryProfile> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/memory/enabled`, {
    method: "PUT",
    headers: authHeaders(token),
    body: JSON.stringify({ enabled }),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as MemoryProfile;
}

export async function addMemoryEntry(content: string): Promise<MemoryProfile> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/memory/entries`, {
    method: "POST",
    headers: authHeaders(token),
    body: JSON.stringify({ content }),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as MemoryProfile;
}

export async function updateMemoryEntry(
  id: string,
  content: string
): Promise<MemoryProfile> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/memory/entries/${id}`, {
    method: "PUT",
    headers: authHeaders(token),
    body: JSON.stringify({ content }),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as MemoryProfile;
}

export async function deleteMemoryEntry(id: string): Promise<MemoryProfile> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/memory/entries/${id}`, {
    method: "DELETE",
    headers: authHeaders(token),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as MemoryProfile;
}

export async function clearMemoryEntries(): Promise<MemoryProfile> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/memory/entries`, {
    method: "DELETE",
    headers: authHeaders(token),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as MemoryProfile;
}

export type ImageGenerateResult = {
  conversationId: string;
  title: string;
  customModelId: string;
  model: string;
  userMessage: ChatMessage;
  assistantMessage: ChatMessage;
};

export async function generateImage(body: {
  conversationId?: string | null;
  projectId?: string | null;
  customModelId: string;
  model: string;
  prompt: string;
  size?: string;
}): Promise<ImageGenerateResult> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/images/generate`, {
    method: "POST",
    headers: authHeaders(token),
    body: JSON.stringify(body),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as ImageGenerateResult;
}

export async function listConversations(): Promise<Conversation[]> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/conversations`, {
    method: "GET",
    headers: authHeaders(token),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as Conversation[];
}

export async function createConversation(body: {
  customModelId: string;
  model?: string;
  title?: string;
  projectId?: string | null;
}): Promise<Conversation> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/conversations`, {
    method: "POST",
    headers: authHeaders(token),
    body: JSON.stringify(body),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as Conversation;
}

export async function getConversation(id: string): Promise<Conversation> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/conversations/${id}`, {
    method: "GET",
    headers: authHeaders(token),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as Conversation;
}

export async function deleteConversation(id: string): Promise<void> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/conversations/${id}`, {
    method: "DELETE",
    headers: authHeaders(token),
  });
  if (!res.ok) throw await parseError(res);
}

export async function renameConversation(
  id: string,
  title: string
): Promise<Conversation> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/conversations/${id}`, {
    method: "PATCH",
    headers: authHeaders(token),
    body: JSON.stringify({ title }),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as Conversation;
}

export type ShareLink = {
  enabled: boolean;
  shareToken: string | null;
  sharePath: string | null;
  sharedAt?: string | null;
};

export type SharedConversation = {
  title: string;
  sharedAt?: string | null;
  messages: ChatMessage[];
};

export async function getConversationShare(id: string): Promise<ShareLink> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/conversations/${id}/share`, {
    method: "GET",
    headers: authHeaders(token),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as ShareLink;
}

export async function enableConversationShare(
  id: string,
  rotate = false
): Promise<ShareLink> {
  const token = requireToken();
  const qs = rotate ? "?rotate=true" : "";
  const res = await fetch(`${API_URL}/api/conversations/${id}/share${qs}`, {
    method: "POST",
    headers: authHeaders(token),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as ShareLink;
}

export async function revokeConversationShare(id: string): Promise<ShareLink> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/conversations/${id}/share`, {
    method: "DELETE",
    headers: authHeaders(token),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as ShareLink;
}

export async function getSharedConversation(
  shareToken: string
): Promise<SharedConversation> {
  const res = await fetch(`${API_URL}/api/share/${encodeURIComponent(shareToken)}`, {
    method: "GET",
    headers: { Accept: "application/json" },
    cache: "no-store",
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as SharedConversation;
}

export async function listProviderModels(
  customModelId: string
): Promise<ProviderModel[]> {
  const token = requireToken();
  const res = await fetch(
    `${API_URL}/api/models/${customModelId}/provider-models`,
    {
      method: "GET",
      headers: authHeaders(token),
    }
  );
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as ProviderModel[];
}

export type ChatStreamHandlers = {
  onMeta?: (data: {
    conversationId: string;
    userMessageId: string;
    title: string;
    model: string;
    customModelId: string;
  }) => void;
  onToken?: (content: string) => void;
  onDone?: (data: {
    conversationId: string;
    assistantMessageId: string;
    content: string;
  }) => void;
  onError?: (message: string) => void;
};

export async function uploadFiles(files: File[]): Promise<import("@/types/chat").UploadedFile[]> {
  const token = requireToken();
  const form = new FormData();
  for (const file of files) {
    form.append("files", file);
  }
  const res = await fetch(`${API_URL}/api/files`, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${token}`,
    },
    body: form,
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as import("@/types/chat").UploadedFile[];
}

export function fileDownloadUrl(fileId: string): string {
  return `${API_URL}/api/files/${fileId}`;
}

export async function listLibraryFiles(): Promise<import("@/types/project").ProjectFile[]> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/library/files`, {
    method: "GET",
    headers: authHeaders(token),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as import("@/types/project").ProjectFile[];
}

export async function uploadLibraryFiles(
  files: File[]
): Promise<import("@/types/project").ProjectFile[]> {
  const token = requireToken();
  const form = new FormData();
  for (const file of files) {
    form.append("files", file);
  }
  const res = await fetch(`${API_URL}/api/library/files`, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${token}`,
    },
    body: form,
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as import("@/types/project").ProjectFile[];
}

export async function deleteLibraryFile(fileId: string): Promise<void> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/library/files/${fileId}`, {
    method: "DELETE",
    headers: authHeaders(token),
  });
  if (!res.ok) throw await parseError(res);
}

export async function listProjects(): Promise<import("@/types/project").Project[]> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/projects`, {
    method: "GET",
    headers: authHeaders(token),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as import("@/types/project").Project[];
}

export async function createProject(body: {
  name: string;
  description?: string;
}): Promise<import("@/types/project").Project> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/projects`, {
    method: "POST",
    headers: authHeaders(token),
    body: JSON.stringify(body),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as import("@/types/project").Project;
}

export async function getProject(
  id: string
): Promise<import("@/types/project").Project> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/projects/${id}`, {
    method: "GET",
    headers: authHeaders(token),
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as import("@/types/project").Project;
}

export async function deleteProject(id: string): Promise<void> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/projects/${id}`, {
    method: "DELETE",
    headers: authHeaders(token),
  });
  if (!res.ok) throw await parseError(res);
}

export async function uploadProjectFiles(
  projectId: string,
  files: File[]
): Promise<import("@/types/project").ProjectFile[]> {
  const token = requireToken();
  const form = new FormData();
  for (const file of files) {
    form.append("files", file);
  }
  const res = await fetch(`${API_URL}/api/projects/${projectId}/files`, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${token}`,
    },
    body: form,
  });
  if (!res.ok) throw await parseError(res);
  return (await res.json()) as import("@/types/project").ProjectFile[];
}

export async function deleteProjectFile(
  projectId: string,
  fileId: string
): Promise<void> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/projects/${projectId}/files/${fileId}`, {
    method: "DELETE",
    headers: authHeaders(token),
  });
  if (!res.ok) throw await parseError(res);
}

async function readChatSse(
  res: Response,
  handlers: ChatStreamHandlers
): Promise<void> {
  if (!res.ok) {
    throw await parseError(res);
  }

  if (!res.body) {
    throw new AuthApiError({
      status: 500,
      error: "Stream Error",
      message: "No response stream from server",
    });
  }

  const reader = res.body.getReader();
  const decoder = new TextDecoder();
  let buffer = "";

  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });

    let boundary = buffer.indexOf("\n\n");
    while (boundary !== -1) {
      const rawEvent = buffer.slice(0, boundary);
      buffer = buffer.slice(boundary + 2);
      parseSseEvent(rawEvent, handlers);
      boundary = buffer.indexOf("\n\n");
    }
  }

  if (buffer.trim()) {
    parseSseEvent(buffer, handlers);
  }
}

export async function streamChat(
  body: {
    conversationId?: string | null;
    projectId?: string | null;
    customModelId: string;
    model: string;
    content: string;
    attachmentIds?: string[];
  },
  handlers: ChatStreamHandlers,
  signal?: AbortSignal
): Promise<void> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/chat/stream`, {
    method: "POST",
    headers: {
      ...authHeaders(token),
      Accept: "text/event-stream",
    },
    body: JSON.stringify(body),
    signal,
  });
  await readChatSse(res, handlers);
}

export async function regenerateChat(
  body: {
    conversationId: string;
    customModelId: string;
    model: string;
    assistantMessageId?: string;
  },
  handlers: ChatStreamHandlers,
  signal?: AbortSignal
): Promise<void> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/chat/regenerate`, {
    method: "POST",
    headers: {
      ...authHeaders(token),
      Accept: "text/event-stream",
    },
    body: JSON.stringify(body),
    signal,
  });
  await readChatSse(res, handlers);
}

export async function editResendChat(
  body: {
    conversationId: string;
    customModelId: string;
    model: string;
    userMessageId: string;
    content: string;
  },
  handlers: ChatStreamHandlers,
  signal?: AbortSignal
): Promise<void> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/chat/edit-resend`, {
    method: "POST",
    headers: {
      ...authHeaders(token),
      Accept: "text/event-stream",
    },
    body: JSON.stringify(body),
    signal,
  });
  await readChatSse(res, handlers);
}

export async function exportConversationMarkdown(id: string): Promise<string> {
  const token = requireToken();
  const res = await fetch(`${API_URL}/api/conversations/${id}/export`, {
    method: "GET",
    headers: {
      Accept: "text/markdown",
      Authorization: `Bearer ${token}`,
    },
  });
  if (!res.ok) throw await parseError(res);
  return await res.text();
}

function parseSseEvent(rawEvent: string, handlers: ChatStreamHandlers) {
  const lines = rawEvent.split("\n");
  let eventName = "message";
  const dataLines: string[] = [];

  for (const line of lines) {
    if (line.startsWith("event:")) {
      eventName = line.slice(6).trim();
    } else if (line.startsWith("data:")) {
      dataLines.push(line.slice(5).trim());
    }
  }

  if (dataLines.length === 0) return;
  const data = dataLines.join("\n");

  try {
    const parsed = JSON.parse(data) as Record<string, unknown>;
    if (eventName === "meta") {
      handlers.onMeta?.({
        conversationId: String(parsed.conversationId ?? ""),
        userMessageId: String(parsed.userMessageId ?? ""),
        title: String(parsed.title ?? ""),
        model: String(parsed.model ?? ""),
        customModelId: String(parsed.customModelId ?? ""),
      });
    } else if (eventName === "token") {
      handlers.onToken?.(String(parsed.content ?? ""));
    } else if (eventName === "done") {
      handlers.onDone?.({
        conversationId: String(parsed.conversationId ?? ""),
        assistantMessageId: String(parsed.assistantMessageId ?? ""),
        content: String(parsed.content ?? ""),
      });
    } else if (eventName === "error") {
      handlers.onError?.(String(parsed.message ?? "Chat failed"));
    }
  } catch {
    // ignore malformed chunks
  }
}
