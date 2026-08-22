"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { FormEvent, useEffect, useMemo, useState } from "react";

import { AuthShell } from "@/components/AuthShell";
import { PasswordStrength } from "@/components/PasswordStrength";
import { TextField } from "@/components/TextField";
import { useAuth } from "@/context/AuthContext";
import { AuthApiError, getAuthConfig, signupRequest } from "@/lib/api";
import { passwordStrength, signupSchema } from "@/lib/validation";

export default function SignupPage() {
  const router = useRouter();
  const { setSession, token, isReady } = useAuth();

  const [fullName, setFullName] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [confirmPassword, setConfirmPassword] = useState("");
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [formError, setFormError] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [signupEnabled, setSignupEnabled] = useState<boolean | null>(null);

  const strength = useMemo(() => passwordStrength(password), [password]);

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

    if (!signupEnabled) {
      setFormError("Signup is disabled. Ask an admin to create your account.");
      return;
    }

    const parsed = signupSchema.safeParse({
      fullName,
      email,
      password,
      confirmPassword,
    });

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
      const response = await signupRequest(parsed.data);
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
                "Too many signup attempts. Please wait a minute and try again."
            : err.status === 403
              ? err.message ||
                "Signup is disabled. Ask an admin to create your account."
              : err.message
        );
      } else if (err instanceof TypeError) {
        setFormError(
          "Cannot reach the server. Make sure the backend is running on port 8080."
        );
      } else {
        setFormError("Signup failed. Please try again.");
      }
    } finally {
      setSubmitting(false);
    }
  }

  if (signupEnabled === null) {
    return (
      <AuthShell
        title="Create your account"
        subtitle="Checking signup status…"
        footer={<p>Loading…</p>}
      >
        <p>Loading…</p>
      </AuthShell>
    );
  }

  if (!signupEnabled) {
    return (
      <AuthShell
        title="Signup closed"
        subtitle="This app is invite-only."
        footer={
          <p>
            Already have an account?{" "}
            <Link href="/login" className="text-link">
              Sign in
            </Link>
          </p>
        }
      >
        <div className="form-banner" role="status">
          Public signup is disabled. Ask an admin to create your account from
          Settings → Users.
        </div>
        <Link href="/login" className="btn-primary" style={{ display: "block", textAlign: "center" }}>
          Go to sign in
        </Link>
      </AuthShell>
    );
  }

  return (
    <AuthShell
      title="Create your admin account"
      subtitle="Self-signup creates your own admin workspace. Regular users are invited by an admin."
      footer={
        <p>
          Already have an account?{" "}
          <Link href="/login" className="text-link">
            Sign in
          </Link>
        </p>
      }
    >
      <form className="auth-form" onSubmit={onSubmit} noValidate>
        {formError ? (
          <div className="form-banner" role="alert">
            {formError}
          </div>
        ) : null}

        <TextField
          label="Full name"
          name="fullName"
          autoComplete="name"
          value={fullName}
          onChange={(e) => setFullName(e.target.value)}
          error={errors.fullName}
          disabled={submitting}
          required
        />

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

        <div>
          <TextField
            label="Password"
            type="password"
            name="password"
            autoComplete="new-password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            error={errors.password}
            hint="8+ chars with upper, lower, number & special character"
            disabled={submitting}
            required
          />
          <PasswordStrength
            password={password}
            score={strength.score}
            label={strength.label}
          />
        </div>

        <TextField
          label="Confirm password"
          type="password"
          name="confirmPassword"
          autoComplete="new-password"
          value={confirmPassword}
          onChange={(e) => setConfirmPassword(e.target.value)}
          error={errors.confirmPassword}
          disabled={submitting}
          required
        />

        <button className="btn-primary" type="submit" disabled={submitting}>
          {submitting ? "Creating account…" : "Create account"}
        </button>
      </form>
    </AuthShell>
  );
}
