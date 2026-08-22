export type ModelPrefs = {
  providerId: string;
  modelId: string;
};

const LEGACY_STORAGE_KEY = "llm_agent_default_model";

function storageKey(userId?: string | null): string {
  return userId
    ? `llm_agent_default_model:${userId}`
    : LEGACY_STORAGE_KEY;
}

function parsePrefs(raw: string | null): ModelPrefs | null {
  if (!raw) return null;
  try {
    const parsed = JSON.parse(raw) as Partial<ModelPrefs>;
    if (
      typeof parsed.providerId === "string" &&
      parsed.providerId &&
      typeof parsed.modelId === "string" &&
      parsed.modelId
    ) {
      return { providerId: parsed.providerId, modelId: parsed.modelId };
    }
    return null;
  } catch {
    return null;
  }
}

/**
 * Read saved default model for a user.
 * When userId is set, only that user's scoped prefs are used — never the old
 * global key (that leaked admin OpenRouter defaults into invite users).
 */
export function readModelPrefs(userId?: string | null): ModelPrefs | null {
  try {
    if (userId) {
      return parsePrefs(localStorage.getItem(storageKey(userId)));
    }
    return (
      parsePrefs(localStorage.getItem(LEGACY_STORAGE_KEY)) ??
      parsePrefs(localStorage.getItem(storageKey(null)))
    );
  } catch {
    return null;
  }
}

export function writeModelPrefs(prefs: ModelPrefs, userId?: string | null) {
  try {
    localStorage.setItem(storageKey(userId), JSON.stringify(prefs));
  } catch {
    // Private mode / blocked storage
  }
}

export function clearModelPrefs(userId?: string | null) {
  try {
    localStorage.removeItem(storageKey(userId));
    if (!userId) localStorage.removeItem(LEGACY_STORAGE_KEY);
  } catch {
    /* ignore */
  }
}
