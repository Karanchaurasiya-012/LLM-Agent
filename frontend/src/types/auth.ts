export type UserRole = "ADMIN" | "USER";

export type UiPermissions = {
  showSettings: boolean;
  showDarkMode: boolean;
  showLogout: boolean;
};

export type User = {
  id: string;
  email: string;
  fullName: string;
  role: UserRole;
  /** Set for USER accounts — the admin workspace they belong to. */
  ownerAdminId?: string | null;
  uiPermissions: UiPermissions;
  allowedCustomModelIds: string[];
  createdAt?: string;
};

export type AuthResponse = {
  accessToken: string;
  tokenType: string;
  expiresInMs: number;
  user: User;
};

export type ApiError = {
  timestamp?: string;
  status: number;
  error: string;
  message: string;
  path?: string;
  fieldErrors?: Record<string, string>;
  details?: string[];
};

export type AdminCreateUserInput = {
  fullName: string;
  email: string;
  password: string;
  uiPermissions: UiPermissions;
  allowedCustomModelIds: string[];
};

export type AdminUpdateUserInput = {
  fullName?: string;
  password?: string;
  enabled?: boolean;
  uiPermissions?: UiPermissions;
  allowedCustomModelIds?: string[];
};

export const ALL_UI_PERMISSIONS: UiPermissions = {
  showSettings: true,
  showDarkMode: true,
  showLogout: true,
};

export function normalizeUser(raw: Partial<User> | null | undefined): User | null {
  if (!raw || !raw.id || !raw.email) return null;
  const role = raw.role === "ADMIN" ? "ADMIN" : "USER";
  const perms = raw.uiPermissions;
  const allowed = Array.isArray(raw.allowedCustomModelIds)
    ? raw.allowedCustomModelIds.filter((id): id is string => Boolean(id))
    : [];
  return {
    id: raw.id,
    email: raw.email,
    fullName: raw.fullName || raw.email,
    role,
    ownerAdminId: role === "ADMIN" ? null : raw.ownerAdminId ?? null,
    uiPermissions: {
      showSettings: role === "ADMIN" ? true : Boolean(perms?.showSettings ?? true),
      showDarkMode: role === "ADMIN" ? true : Boolean(perms?.showDarkMode ?? true),
      showLogout: role === "ADMIN" ? true : Boolean(perms?.showLogout ?? true),
    },
    allowedCustomModelIds: role === "ADMIN" ? [] : allowed,
    createdAt: raw.createdAt,
  };
}
