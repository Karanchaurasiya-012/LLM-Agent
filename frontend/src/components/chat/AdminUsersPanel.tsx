"use client";

import { FormEvent, useCallback, useEffect, useMemo, useState } from "react";

import {
  AuthApiError,
  createAdminUser,
  createInviteLink,
  deleteAdminUser,
  getAdminUsage,
  listAdminUsers,
  listCustomModels,
  listInviteLinks,
  revokeInviteLink,
  updateAdminUser,
  type InviteLink,
  type UsageSummary,
} from "@/lib/api";
import type { UiPermissions, User } from "@/types/auth";
import { ALL_UI_PERMISSIONS } from "@/types/auth";
import type { CustomModel } from "@/types/models";

type FormState = {
  fullName: string;
  email: string;
  password: string;
  uiPermissions: UiPermissions;
  allowedCustomModelIds: string[];
};

type InviteDraft = {
  uiPermissions: UiPermissions;
  allowedCustomModelIds: string[];
};

const EMPTY_FORM: FormState = {
  fullName: "",
  email: "",
  password: "",
  uiPermissions: { ...ALL_UI_PERMISSIONS },
  allowedCustomModelIds: [],
};

function formatTokens(n: number): string {
  if (!Number.isFinite(n) || n <= 0) return "0";
  if (n >= 1_000_000) return `${(n / 1_000_000).toFixed(1)}M`;
  if (n >= 1_000) return `${(n / 1_000).toFixed(1)}k`;
  return String(Math.round(n));
}

function inviteAbsoluteUrl(joinPath: string): string {
  if (typeof window === "undefined") return joinPath;
  return `${window.location.origin}${joinPath.startsWith("/") ? "" : "/"}${joinPath}`;
}

function defaultInviteDraft(providers: CustomModel[]): InviteDraft {
  return {
    uiPermissions: { ...ALL_UI_PERMISSIONS },
    allowedCustomModelIds:
      providers.length === 1 ? [providers[0].id] : providers.map((p) => p.id),
  };
}

export function AdminUsersPanel() {
  const [users, setUsers] = useState<User[]>([]);
  const [providers, setProviders] = useState<CustomModel[]>([]);
  const [invites, setInvites] = useState<InviteLink[]>([]);
  const [usage, setUsage] = useState<UsageSummary | null>(null);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [inviteBusy, setInviteBusy] = useState(false);
  const [usageLoading, setUsageLoading] = useState(false);
  const [error, setError] = useState("");
  const [inviteNote, setInviteNote] = useState("");
  const [formOpen, setFormOpen] = useState(false);
  const [inviteConfigOpen, setInviteConfigOpen] = useState(false);
  const [usageOpen, setUsageOpen] = useState(false);
  const [form, setForm] = useState<FormState>(EMPTY_FORM);
  const [inviteDraft, setInviteDraft] = useState<InviteDraft>({
    uiPermissions: { ...ALL_UI_PERMISSIONS },
    allowedCustomModelIds: [],
  });
  const [editingId, setEditingId] = useState<string | null>(null);
  const [deletingId, setDeletingId] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setError("");
    try {
      const [nextUsers, nextProviders, nextInvites, nextUsage] =
        await Promise.all([
          listAdminUsers(),
          listCustomModels(),
          listInviteLinks(),
          getAdminUsage().catch(() => null),
        ]);
      setUsers(nextUsers);
      setProviders(nextProviders);
      setInvites(nextInvites);
      if (nextUsage) setUsage(nextUsage);
      setInviteDraft((prev) => {
        if (prev.allowedCustomModelIds.length > 0) return prev;
        return defaultInviteDraft(nextProviders);
      });
    } catch (err) {
      setError(
        err instanceof AuthApiError ? err.message : "Could not load users"
      );
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  const activeInvite = useMemo(
    () => invites.find((item) => item.enabled) ?? null,
    [invites]
  );

  const providerNameById = useMemo(
    () => new Map(providers.map((p) => [p.id, p.name])),
    [providers]
  );

  async function loadUsage() {
    setUsageLoading(true);
    setError("");
    try {
      const next = await getAdminUsage();
      setUsage(next);
    } catch (err) {
      setError(
        err instanceof AuthApiError ? err.message : "Could not load token usage"
      );
    } finally {
      setUsageLoading(false);
    }
  }

  async function openUsage() {
    setUsageOpen(true);
    setFormOpen(false);
    setInviteConfigOpen(false);
    await loadUsage();
  }

  function openCreate() {
    setEditingId(null);
    setUsageOpen(false);
    setInviteConfigOpen(false);
    setForm({
      ...EMPTY_FORM,
      allowedCustomModelIds:
        providers.length === 1 ? [providers[0].id] : [],
    });
    setFormOpen(true);
    setError("");
  }

  function openEdit(user: User) {
    if (user.role === "ADMIN") return;
    setEditingId(user.id);
    setUsageOpen(false);
    setInviteConfigOpen(false);
    setForm({
      fullName: user.fullName,
      email: user.email,
      password: "",
      uiPermissions: { ...user.uiPermissions },
      allowedCustomModelIds: [...(user.allowedCustomModelIds ?? [])],
    });
    setFormOpen(true);
    setError("");
  }

  function cancel() {
    setFormOpen(false);
    setEditingId(null);
    setForm(EMPTY_FORM);
  }

  function openInviteConfig() {
    setFormOpen(false);
    setUsageOpen(false);
    setInviteDraft(defaultInviteDraft(providers));
    setInviteConfigOpen(true);
    setInviteNote("");
    setError("");
  }

  async function onSubmit(event: FormEvent) {
    event.preventDefault();
    if (form.allowedCustomModelIds.length === 0) {
      setError("Select at least one model this user can chat with");
      return;
    }
    setSaving(true);
    setError("");
    try {
      if (editingId) {
        await updateAdminUser(editingId, {
          fullName: form.fullName.trim(),
          password: form.password.trim() || undefined,
          uiPermissions: form.uiPermissions,
          allowedCustomModelIds: form.allowedCustomModelIds,
        });
      } else {
        await createAdminUser({
          fullName: form.fullName.trim(),
          email: form.email.trim(),
          password: form.password,
          uiPermissions: form.uiPermissions,
          allowedCustomModelIds: form.allowedCustomModelIds,
        });
      }
      cancel();
      await load();
    } catch (err) {
      setError(
        err instanceof AuthApiError
          ? err.message
          : "Could not save user account"
      );
    } finally {
      setSaving(false);
    }
  }

  async function onDelete(user: User) {
    if (user.role === "ADMIN") return;
    const ok = window.confirm(`Remove user “${user.fullName}”?`);
    if (!ok) return;
    setDeletingId(user.id);
    setError("");
    try {
      await deleteAdminUser(user.id);
      setUsers((prev) => prev.filter((item) => item.id !== user.id));
    } catch (err) {
      setError(
        err instanceof AuthApiError ? err.message : "Could not remove user"
      );
    } finally {
      setDeletingId(null);
    }
  }

  async function onGenerateInvite() {
    if (inviteDraft.allowedCustomModelIds.length === 0) {
      setError("Select at least one model for people who join via this link");
      return;
    }
    setInviteBusy(true);
    setError("");
    setInviteNote("");
    try {
      const link = await createInviteLink({
        uiPermissions: inviteDraft.uiPermissions,
        allowedCustomModelIds: inviteDraft.allowedCustomModelIds,
      });
      const url = inviteAbsoluteUrl(link.joinPath);
      try {
        await navigator.clipboard.writeText(url);
        setInviteNote("Invite link created and copied. Share it with your team.");
      } catch {
        setInviteNote("Invite link ready — copy it below.");
      }
      setInviteConfigOpen(false);
      await load();
    } catch (err) {
      setError(
        err instanceof AuthApiError
          ? err.message
          : "Could not create invite link"
      );
    } finally {
      setInviteBusy(false);
    }
  }

  async function onCopyInvite() {
    if (!activeInvite) return;
    const url = inviteAbsoluteUrl(activeInvite.joinPath);
    try {
      await navigator.clipboard.writeText(url);
      setInviteNote("Invite link copied.");
    } catch {
      setInviteNote("Could not copy — select the URL and copy manually.");
    }
  }

  async function onRevokeInvite() {
    if (!activeInvite) return;
    const ok = window.confirm(
      "Revoke this invite link? People won’t be able to join with it."
    );
    if (!ok) return;
    setInviteBusy(true);
    setError("");
    try {
      await revokeInviteLink(activeInvite.id);
      setInviteNote("Invite link revoked.");
      await load();
    } catch (err) {
      setError(
        err instanceof AuthApiError ? err.message : "Could not revoke invite"
      );
    } finally {
      setInviteBusy(false);
    }
  }

  function toggleFormPerm(key: keyof UiPermissions) {
    setForm((prev) => ({
      ...prev,
      uiPermissions: {
        ...prev.uiPermissions,
        [key]: !prev.uiPermissions[key],
      },
    }));
  }

  function toggleFormModel(id: string) {
    setForm((prev) => {
      const has = prev.allowedCustomModelIds.includes(id);
      return {
        ...prev,
        allowedCustomModelIds: has
          ? prev.allowedCustomModelIds.filter((item) => item !== id)
          : [...prev.allowedCustomModelIds, id],
      };
    });
  }

  function toggleInvitePerm(key: keyof UiPermissions) {
    setInviteDraft((prev) => ({
      ...prev,
      uiPermissions: {
        ...prev.uiPermissions,
        [key]: !prev.uiPermissions[key],
      },
    }));
  }

  function toggleInviteModel(id: string) {
    setInviteDraft((prev) => {
      const has = prev.allowedCustomModelIds.includes(id);
      return {
        ...prev,
        allowedCustomModelIds: has
          ? prev.allowedCustomModelIds.filter((item) => item !== id)
          : [...prev.allowedCustomModelIds, id],
      };
    });
  }

  const managedUsers = users.filter((user) => user.role !== "ADMIN");
  const showMain = !formOpen;

  return (
    <section className="settings-panel admin-users-panel">
      <header className="settings-panel-header models-header admin-users-hero">
        <div>
          <p className="models-eyebrow">Access</p>
          <h3>User accounts</h3>
          <p>
            Invite teammates with controlled access, or create accounts by hand.
            Token usage is estimated after each successful chat reply.
          </p>
        </div>
        {showMain ? (
          <div className="admin-users-header-actions">
            <button
              type="button"
              className="btn-ghost-sm"
              onClick={() => void openUsage()}
            >
              Token usage
            </button>
            <button type="button" className="btn-add-model" onClick={openCreate}>
              + New user
            </button>
          </div>
        ) : null}
      </header>

      {error ? (
        <div className="form-banner models-banner" role="alert">
          {error}
        </div>
      ) : null}

      {showMain ? (
        <article className="admin-access-card admin-invite-only">
          <div className="admin-access-card-head">
            <div>
              <p className="admin-step-label">Invite</p>
              <h4>Share a join link</h4>
              <p>
                First choose models and menu options, then generate the URL.
                Anyone who joins becomes a User under your workspace. For a
                single account, use <strong>+ New user</strong> above.
              </p>
            </div>
          </div>

          {!inviteConfigOpen ? (
            <div className="admin-invite-summary">
              {activeInvite ? (
                <div className="admin-invite-active">
                  <span className="admin-invite-status">Active link</span>
                  <code className="admin-invite-url">
                    {inviteAbsoluteUrl(activeInvite.joinPath)}
                  </code>
                  <div className="admin-invite-meta-row">
                    <span>
                      Joined: <strong>{activeInvite.useCount}</strong>
                    </span>
                    <span>
                      Models:{" "}
                      <strong>
                        {(activeInvite.allowedCustomModelIds ?? [])
                          .map((id) => providerNameById.get(id) ?? "Model")
                          .join(", ") || "—"}
                      </strong>
                    </span>
                  </div>
                  <div className="admin-invite-actions">
                    <button
                      type="button"
                      className="btn-ghost-sm"
                      onClick={() => void onCopyInvite()}
                      disabled={inviteBusy}
                    >
                      Copy link
                    </button>
                    <button
                      type="button"
                      className="btn-ghost-sm"
                      onClick={openInviteConfig}
                      disabled={inviteBusy || providers.length === 0}
                    >
                      New link…
                    </button>
                    <button
                      type="button"
                      className="btn-danger-sm"
                      onClick={() => void onRevokeInvite()}
                      disabled={inviteBusy}
                    >
                      Revoke
                    </button>
                  </div>
                </div>
              ) : (
                <div className="admin-invite-empty">
                  <p>No active invite yet.</p>
                  <button
                    type="button"
                    className="btn-primary-sm"
                    onClick={openInviteConfig}
                    disabled={providers.length === 0}
                  >
                    Configure & generate link
                  </button>
                </div>
              )}

              {providers.length === 0 ? (
                <p className="admin-invite-hint">
                  Add a provider under <strong>Custom models</strong> before
                  inviting anyone.
                </p>
              ) : null}

              {inviteNote ? (
                <p className="admin-invite-note" role="status">
                  {inviteNote}
                </p>
              ) : null}
            </div>
          ) : (
            <div className="admin-invite-config">
              <p className="admin-invite-config-title">
                Decide access, then create the link
              </p>

              <div className="admin-perm-block">
                <p className="admin-perm-title">Models they can use</p>
                <p className="admin-perm-copy">
                  Pick from your Custom models. Joiners only chat with these.
                </p>
                <div className="admin-perm-grid">
                  {providers.map((provider) => (
                    <label key={provider.id} className="admin-perm-item">
                      <input
                        type="checkbox"
                        checked={inviteDraft.allowedCustomModelIds.includes(
                          provider.id
                        )}
                        onChange={() => toggleInviteModel(provider.id)}
                        disabled={inviteBusy}
                      />
                      <span>
                        <strong>{provider.name}</strong>
                        <small>{provider.baseUrl}</small>
                      </span>
                    </label>
                  ))}
                </div>
              </div>

              <div className="admin-perm-block">
                <p className="admin-perm-title">Profile menu options</p>
                <p className="admin-perm-copy">
                  Chat stays on for everyone. Toggle extras for invitees.
                </p>
                <div className="admin-perm-grid admin-perm-grid-3">
                  <label className="admin-perm-item">
                    <input
                      type="checkbox"
                      checked={inviteDraft.uiPermissions.showSettings}
                      onChange={() => toggleInvitePerm("showSettings")}
                      disabled={inviteBusy}
                    />
                    <span>
                      <strong>Settings</strong>
                      <small>Appearance & account</small>
                    </span>
                  </label>
                  <label className="admin-perm-item">
                    <input
                      type="checkbox"
                      checked={inviteDraft.uiPermissions.showDarkMode}
                      onChange={() => toggleInvitePerm("showDarkMode")}
                      disabled={inviteBusy}
                    />
                    <span>
                      <strong>Dark mode</strong>
                      <small>Theme toggle</small>
                    </span>
                  </label>
                  <label className="admin-perm-item">
                    <input
                      type="checkbox"
                      checked={inviteDraft.uiPermissions.showLogout}
                      onChange={() => toggleInvitePerm("showLogout")}
                      disabled={inviteBusy}
                    />
                    <span>
                      <strong>Sign out</strong>
                      <small>Logout control</small>
                    </span>
                  </label>
                </div>
              </div>

              <div className="model-form-actions">
                <button
                  type="button"
                  className="btn-ghost-sm"
                  onClick={() => setInviteConfigOpen(false)}
                  disabled={inviteBusy}
                >
                  Cancel
                </button>
                <button
                  type="button"
                  className="btn-primary-sm"
                  onClick={() => void onGenerateInvite()}
                  disabled={
                    inviteBusy || inviteDraft.allowedCustomModelIds.length === 0
                  }
                >
                  {inviteBusy ? "Creating…" : "Create invite link"}
                </button>
              </div>
            </div>
          )}
        </article>
      ) : null}

      {usageOpen ? (
        <div className="admin-usage-panel">
          <div className="admin-usage-head">
            <div>
              <p className="admin-usage-title">Token usage</p>
              <p className="admin-usage-copy">
                Estimated after each successful reply:{" "}
                <strong>~characters ÷ 4</strong> for prompt + completion.
                Counts update only when a chat finishes — failed or empty
                replies don’t add tokens.
              </p>
            </div>
            <div className="admin-usage-head-actions">
              <button
                type="button"
                className="btn-ghost-sm"
                onClick={() => void loadUsage()}
                disabled={usageLoading}
              >
                {usageLoading ? "Refreshing…" : "Refresh"}
              </button>
              <button
                type="button"
                className="btn-ghost-sm"
                onClick={() => setUsageOpen(false)}
              >
                Close
              </button>
            </div>
          </div>

          {usageLoading && !usage ? (
            <p className="models-loading">Loading usage…</p>
          ) : usage ? (
            <>
              <div className="admin-usage-stats">
                <div className="admin-usage-stat">
                  <span className="admin-usage-stat-label">Today</span>
                  <strong>{formatTokens(usage.todayTokens)}</strong>
                  <small>
                    {usage.todayRequests} chats · {usage.today}
                  </small>
                </div>
                <div className="admin-usage-stat">
                  <span className="admin-usage-stat-label">This month</span>
                  <strong>{formatTokens(usage.monthTokens)}</strong>
                  <small>
                    {usage.monthRequests} chats · {usage.month}
                  </small>
                </div>
              </div>

              <div className="admin-usage-table-wrap">
                <table className="admin-usage-table">
                  <thead>
                    <tr>
                      <th>Account</th>
                      <th>Today</th>
                      <th>Month</th>
                    </tr>
                  </thead>
                  <tbody>
                    {(usage.users ?? []).map((row) => (
                      <tr key={row.userId}>
                        <td>
                          <strong>{row.fullName}</strong>
                          <span>
                            {row.email} ·{" "}
                            {row.role === "ADMIN" ? "Admin" : "User"}
                          </span>
                        </td>
                        <td>
                          <strong>{formatTokens(row.todayTokens)}</strong>
                          <span>{row.todayRequests} chats</span>
                        </td>
                        <td>
                          <strong>{formatTokens(row.monthTokens)}</strong>
                          <span>{row.monthRequests} chats</span>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </>
          ) : (
            <p className="admin-usage-copy">
              No usage yet. Complete one successful chat to start tracking.
            </p>
          )}
        </div>
      ) : null}

      {formOpen ? (
        <form className="model-form admin-user-form" onSubmit={onSubmit}>
          <div className="model-form-head">
            <div>
              <p className="model-form-title">
                {editingId ? "Edit user" : "Create user"}
              </p>
              <p className="model-form-sub">
                They sign in as <strong>User</strong> and stay linked to your
                admin workspace.
              </p>
            </div>
          </div>

          <label className="model-field">
            <span>Full name</span>
            <input
              value={form.fullName}
              onChange={(e) =>
                setForm((f) => ({ ...f, fullName: e.target.value }))
              }
              required
              maxLength={80}
              disabled={saving}
            />
          </label>

          <label className="model-field">
            <span>Email / username</span>
            <input
              type="email"
              value={form.email}
              onChange={(e) =>
                setForm((f) => ({ ...f, email: e.target.value }))
              }
              required
              disabled={saving || Boolean(editingId)}
            />
          </label>

          <label className="model-field">
            <span>{editingId ? "New password (optional)" : "Password"}</span>
            <input
              type="password"
              value={form.password}
              onChange={(e) =>
                setForm((f) => ({ ...f, password: e.target.value }))
              }
              required={!editingId}
              minLength={editingId ? undefined : 8}
              disabled={saving}
              autoComplete="new-password"
            />
          </label>

          <div className="admin-perm-block">
            <p className="admin-perm-title">Allowed models</p>
            <p className="admin-perm-copy">
              Choose one or more providers from your Custom models.
            </p>
            {providers.length === 0 ? (
              <p className="admin-perm-copy">
                No providers yet. Add one under <strong>Custom models</strong>{" "}
                first.
              </p>
            ) : (
              <div className="admin-perm-grid">
                {providers.map((provider) => (
                  <label key={provider.id} className="admin-perm-item">
                    <input
                      type="checkbox"
                      checked={form.allowedCustomModelIds.includes(provider.id)}
                      onChange={() => toggleFormModel(provider.id)}
                      disabled={saving}
                    />
                    <span>
                      <strong>{provider.name}</strong>
                      <small>{provider.baseUrl}</small>
                    </span>
                  </label>
                ))}
              </div>
            )}
          </div>

          <div className="admin-perm-block">
            <p className="admin-perm-title">Show on profile menu</p>
            <div className="admin-perm-grid admin-perm-grid-3">
              <label className="admin-perm-item">
                <input
                  type="checkbox"
                  checked={form.uiPermissions.showSettings}
                  onChange={() => toggleFormPerm("showSettings")}
                  disabled={saving}
                />
                <span>
                  <strong>Settings</strong>
                  <small>Appearance & account</small>
                </span>
              </label>
              <label className="admin-perm-item">
                <input
                  type="checkbox"
                  checked={form.uiPermissions.showDarkMode}
                  onChange={() => toggleFormPerm("showDarkMode")}
                  disabled={saving}
                />
                <span>
                  <strong>Dark mode</strong>
                  <small>Theme toggle</small>
                </span>
              </label>
              <label className="admin-perm-item">
                <input
                  type="checkbox"
                  checked={form.uiPermissions.showLogout}
                  onChange={() => toggleFormPerm("showLogout")}
                  disabled={saving}
                />
                <span>
                  <strong>Sign out</strong>
                  <small>Logout control</small>
                </span>
              </label>
            </div>
          </div>

          <div className="model-form-actions">
            <button
              type="button"
              className="btn-ghost-sm"
              onClick={cancel}
              disabled={saving}
            >
              Cancel
            </button>
            <button
              type="submit"
              className="btn-primary-sm"
              disabled={saving || providers.length === 0}
            >
              {saving ? "Saving…" : editingId ? "Update user" : "Create user"}
            </button>
          </div>
        </form>
      ) : null}

      {showMain ? (
        <div className="admin-users-section">
          <div className="admin-users-section-head">
            <h4>People in your workspace</h4>
            <span>{managedUsers.length} users</span>
          </div>

          {loading ? (
            <div className="models-loading">Loading users…</div>
          ) : managedUsers.length === 0 ? (
            <div className="admin-users-empty">
              <p className="models-empty-title">No users yet</p>
              <p className="models-empty-copy">
                Generate an invite link above, or create a user manually.
              </p>
            </div>
          ) : (
            <ul className="admin-user-list" aria-label="Managed users">
              {managedUsers.map((user) => (
                <li key={user.id} className="admin-user-row is-compact">
                  <div className="admin-user-identity">
                    <div className="admin-user-avatar" aria-hidden="true">
                      {user.fullName.charAt(0).toUpperCase()}
                    </div>
                    <div>
                      <div className="admin-user-name-line">
                        <p className="admin-user-name">{user.fullName}</p>
                        <span className="admin-user-badge">User</span>
                      </div>
                      <p className="admin-user-email">{user.email}</p>
                    </div>
                  </div>

                  <div className="admin-user-actions">
                    <button
                      type="button"
                      className="btn-ghost-sm"
                      onClick={() => openEdit(user)}
                      disabled={Boolean(deletingId)}
                    >
                      Edit
                    </button>
                    <button
                      type="button"
                      className="btn-danger-sm"
                      onClick={() => void onDelete(user)}
                      disabled={deletingId === user.id}
                    >
                      {deletingId === user.id ? "…" : "Remove"}
                    </button>
                  </div>
                </li>
              ))}
            </ul>
          )}
        </div>
      ) : null}
    </section>
  );
}
