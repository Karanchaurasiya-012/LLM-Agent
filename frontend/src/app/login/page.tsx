"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { FormEvent, useEffect, useState } from "react";

import { AuthShell } from "@/components/AuthShell";
import { TextField } from "@/components/TextField";
import { useAuth } from "@/context/AuthContext";
import { AuthApiError, getAuthConfig, loginRequest } from "@/lib/api";
import { loginSchema } from "@/lib/validation";
import type { UserRole } from "@/types/auth";

export default function LoginPage() {
  const router = useRouter();
  const { setSession, token, isReady } = useAuth();

  const [loginAs, setLoginAs] = useState<UserRole>("USER");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [formError, setFormError] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [signupEnabled, setSignupEnabled] = useState(false);

  useEffect(() => {
    if (isReady && token) {
      router.replace("/chat");
    }
  }, [isReady, token, router]);

  useEffect(() => {
    let cancelled = false;
    void getAuthConfig()
      .then((config) => {
        if (!cancelled) setSignupEnabled(config.signupEnabled);
      })
      .catch(() => {
        if (!cancelled) setSignupEnabled(false);
      });
    return () => {
      cancelled = true;
    };
  }, []);

  async function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setFormError("");

    const parsed = loginSchema.safeParse({ email, password, loginAs });
    if (!parsed.success) {
      const next: Record<string, string> = {};
      for (const issue of parsed.error.issues) {
        const key = String(issue.path[0] ?? "form");
        if (!next[key]) next[key] = issue.message;
      }
      setErrors(next);
      return;
    }

    setErrors({});
    setSubmitting(true);

    try {
      const response = await loginRequest(parsed.data);
      setSession(response);
      router.replace("/chat");
    } catch (err) {
      if (err instanceof AuthApiError) {
        if (err.fieldErrors) {
          setErrors(err.fieldErrors);
        }
        setFormError(
          err.status === 429
            ? err.message ||
                "Too many login attempts. Please wait a minute and try again."
            : err.message
        );
      } else if (err instanceof TypeError) {
        setFormError(
          "Cannot reach the server. Make sure the backend is running on port 8080."
        );
      } else {
        setFormError("Login failed. Please try again.");
      }
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <AuthShell
      title="Welcome back"
      subtitle="Choose how you want to sign in, then continue."
      footer={
        signupEnabled ? (
          <p>
            Need your own admin workspace?{" "}
            <Link href="/signup" className="text-link">
              Create an account
            </Link>
          </p>
        ) : (
          <p>
            Signup is closed. If you are a user, ask your admin to create your
            account.
          </p>
        )
      }
    >
      <form className="auth-form" onSubmit={onSubmit} noValidate>
        {formError ? (
          <div className="form-banner" role="alert">
            {formError}
          </div>
        ) : null}

        <div className="login-role-picker" role="radiogroup" aria-label="Login as">
          <button
            type="button"
            className={`login-role-card ${loginAs === "USER" ? "is-active" : ""}`}
            role="radio"
            aria-checked={loginAs === "USER"}
            onClick={() => setLoginAs("USER")}
            disabled={submitting}
          >
            <strong>User</strong>
            <small>Chat with your allowed tools</small>
          </button>
          <button
            type="button"
            className={`login-role-card ${loginAs === "ADMIN" ? "is-active" : ""}`}
            role="radio"
            aria-checked={loginAs === "ADMIN"}
            onClick={() => setLoginAs("ADMIN")}
            disabled={submitting}
          >
            <strong>Admin</strong>
            <small>Manage users & settings</small>
          </button>
        </div>

        <TextField
          label="Email"
          type="email"
          name="email"
          autoComplete="email"
          inputMode="email"
          value={email}
          onChange={(e) => setEmail(e.target.value)}
          error={errors.email}
          disabled={submitting}
          required
        />

        <TextField
          label="Password"
          type="password"
          name="password"
          autoComplete="current-password"
          value={password}
          onChange={(e) => setPassword(e.target.value)}
          error={errors.password}
          disabled={submitting}
          required
        />

        <button className="btn-primary" type="submit" disabled={submitting}>
          {submitting
            ? "Signing in…"
            : loginAs === "ADMIN"
              ? "Sign in as Admin"
              : "Sign in as User"}
        </button>
      </form>
    </AuthShell>
  );
}
