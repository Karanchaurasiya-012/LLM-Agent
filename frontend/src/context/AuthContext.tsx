"use client";

import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
  type ReactNode,
} from "react";

import {
  AuthApiError,
  clearAuth,
  getStoredToken,
  getStoredUser,
  meRequest,
  persistAuth,
  persistUser,
} from "@/lib/api";
import type { AuthResponse, User } from "@/types/auth";
import { normalizeUser } from "@/types/auth";

type AuthContextValue = {
  user: User | null;
  token: string | null;
  isReady: boolean;
  isAdmin: boolean;
  setSession: (response: AuthResponse) => void;
  logout: () => void;
};

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<User | null>(null);
  const [token, setToken] = useState<string | null>(null);
  const [isReady, setIsReady] = useState(false);

  useEffect(() => {
    let cancelled = false;

    async function restoreSession() {
      const storedToken = getStoredToken();
      const storedUser = getStoredUser();

      if (!storedToken) {
        clearAuth();
        if (!cancelled) {
          setUser(null);
          setToken(null);
          setIsReady(true);
        }
        return;
      }

      try {
        // Confirm the user still exists (e.g. after a DB wipe).
        const liveUser = await meRequest(storedToken);
        if (cancelled) return;
        persistUser(liveUser);
        setUser(liveUser);
        setToken(storedToken);
      } catch (err) {
        const unauthorized =
          err instanceof AuthApiError &&
          (err.status === 401 || err.status === 403);

        if (unauthorized) {
          clearAuth();
          if (!cancelled) {
            setUser(null);
            setToken(null);
          }
        } else if (!cancelled) {
          // Backend briefly unreachable — keep last known local session.
          setUser(storedUser);
          setToken(storedToken);
        }
      } finally {
        if (!cancelled) setIsReady(true);
      }
    }

    void restoreSession();
    return () => {
      cancelled = true;
    };
  }, []);

  const setSession = useCallback((response: AuthResponse) => {
    const nextUser = normalizeUser(response.user);
    persistAuth({ ...response, user: nextUser! });
    setUser(nextUser);
    setToken(response.accessToken);
  }, []);

  const logout = useCallback(() => {
    clearAuth();
    setUser(null);
    setToken(null);
  }, []);

  const isAdmin = user?.role === "ADMIN";

  const value = useMemo(
    () => ({ user, token, isReady, isAdmin, setSession, logout }),
    [user, token, isReady, isAdmin, setSession, logout]
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error("useAuth must be used within AuthProvider");
  }
  return ctx;
}
