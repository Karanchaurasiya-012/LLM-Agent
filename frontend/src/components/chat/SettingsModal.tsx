"use client";

import { useEffect, useId, useState } from "react";

import { AdminUsersPanel } from "@/components/chat/AdminUsersPanel";
import { CustomModelsPanel } from "@/components/chat/CustomModelsPanel";
import { MemoryPanel } from "@/components/chat/MemoryPanel";
import { useAuth } from "@/context/AuthContext";
import { useTheme, type ThemeMode } from "@/context/ThemeContext";

type SettingsModalProps = {
  onClose: () => void;
  onDefaultModelChanged?: () => void;
};

type SettingsSection = "custom-models" | "appearance" | "users" | "memory";

export function SettingsModal({ onClose, onDefaultModelChanged }: SettingsModalProps) {
  const titleId = useId();
  const { isAdmin, user } = useAuth();
  const canAppearance = isAdmin || Boolean(user?.uiPermissions.showDarkMode);
  const [active, setActive] = useState<SettingsSection>(isAdmin ? "users" : "memory");
  const { theme, setTheme } = useTheme();

  useEffect(() => {
    function onKeyDown(event: KeyboardEvent) {
      if (event.key === "Escape") onClose();
    }

    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    document.addEventListener("keydown", onKeyDown);

    return () => {
      document.body.style.overflow = previousOverflow;
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [onClose]);

  return (
    <div className="settings-overlay" role="presentation" onClick={onClose}>
      <div
        className="settings-modal"
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        onClick={(event) => event.stopPropagation()}
      >
        <div className="settings-nav">
          <button
            type="button"
            className="settings-close"
            onClick={onClose}
            aria-label="Close settings"
          >
            <CloseIcon />
          </button>

          <h2 id={titleId} className="settings-nav-title">
            Settings
          </h2>

          <nav className="settings-nav-list" aria-label="Settings sections">
            {isAdmin ? (
              <button
                type="button"
                className={`settings-nav-item ${active === "users" ? "is-active" : ""}`}
                onClick={() => setActive("users")}
              >
                <UsersIcon />
                <span>Users</span>
              </button>
            ) : null}
            {isAdmin ? (
              <button
                type="button"
                className={`settings-nav-item ${active === "custom-models" ? "is-active" : ""}`}
                onClick={() => setActive("custom-models")}
              >
                <CodeIcon />
                <span>Custom models</span>
              </button>
            ) : null}
            <button
              type="button"
              className={`settings-nav-item ${active === "memory" ? "is-active" : ""}`}
              onClick={() => setActive("memory")}
            >
              <MemoryIcon />
              <span>Memory</span>
            </button>
            {canAppearance ? (
              <button
                type="button"
                className={`settings-nav-item ${active === "appearance" ? "is-active" : ""}`}
                onClick={() => setActive("appearance")}
              >
                <ThemeIcon />
                <span>Appearance</span>
              </button>
            ) : null}
          </nav>
        </div>

        <div className="settings-content">
          {active === "users" && isAdmin ? <AdminUsersPanel /> : null}
          {active === "custom-models" && isAdmin ? (
            <CustomModelsPanel onDefaultChanged={onDefaultModelChanged} />
          ) : null}
          {active === "memory" ? <MemoryPanel /> : null}
          {active === "appearance" && canAppearance ? (
            <AppearancePanel theme={theme} onThemeChange={setTheme} />
          ) : null}
        </div>
      </div>
    </div>
  );
}

function AppearancePanel({
  theme,
  onThemeChange,
}: {
  theme: ThemeMode;
  onThemeChange: (theme: ThemeMode) => void;
}) {
  return (
    <div className="appearance-panel">
      <header className="appearance-panel-header">
        <h3>Appearance</h3>
        <p>Choose light or dark. Your choice is saved on this device.</p>
      </header>

      <div className="theme-choice-row" role="radiogroup" aria-label="Color theme">
        <button
          type="button"
          className={`theme-choice ${theme === "light" ? "is-active" : ""}`}
          role="radio"
          aria-checked={theme === "light"}
          onClick={() => onThemeChange("light")}
        >
          <span className="theme-choice-swatch theme-choice-swatch-light" aria-hidden="true" />
          <span>
            <strong>Light</strong>
            <small>Bright workspace</small>
          </span>
        </button>
        <button
          type="button"
          className={`theme-choice ${theme === "dark" ? "is-active" : ""}`}
          role="radio"
          aria-checked={theme === "dark"}
          onClick={() => onThemeChange("dark")}
        >
          <span className="theme-choice-swatch theme-choice-swatch-dark" aria-hidden="true" />
          <span>
            <strong>Dark</strong>
            <small>Low-light focus</small>
          </span>
        </button>
      </div>
    </div>
  );
}

function CloseIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="M6 6l12 12M18 6 6 18"
        stroke="currentColor"
        strokeWidth="1.8"
        strokeLinecap="round"
      />
    </svg>
  );
}

function CodeIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="m8 16-4-4 4-4M16 8l4 4-4 4M13.5 6l-3 12"
        stroke="currentColor"
        strokeWidth="1.7"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  );
}

function ThemeIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="M12 3v2M12 19v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M3 12h2M19 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"
        stroke="currentColor"
        strokeWidth="1.7"
        strokeLinecap="round"
      />
      <circle cx="12" cy="12" r="3.5" stroke="currentColor" strokeWidth="1.7" />
    </svg>
  );
}

function UsersIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2"
        stroke="currentColor"
        strokeWidth="1.7"
        strokeLinecap="round"
      />
      <circle cx="9" cy="7" r="3.5" stroke="currentColor" strokeWidth="1.7" />
      <path
        d="M22 21v-2a3.5 3.5 0 0 0-2.5-3.35M16.5 3.6a3.5 3.5 0 0 1 0 6.8"
        stroke="currentColor"
        strokeWidth="1.7"
        strokeLinecap="round"
      />
    </svg>
  );
}

function MemoryIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="M12 3a6 6 0 0 0-6 6c0 2.2 1.2 4.1 3 5.1V16a2 2 0 0 0 2 2h2a2 2 0 0 0 2-2v-1.9c1.8-1 3-2.9 3-5.1a6 6 0 0 0-6-6Z"
        stroke="currentColor"
        strokeWidth="1.7"
        strokeLinejoin="round"
      />
      <path
        d="M10 21h4"
        stroke="currentColor"
        strokeWidth="1.7"
        strokeLinecap="round"
      />
    </svg>
  );
}
