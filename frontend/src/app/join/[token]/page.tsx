"use client";

import Link from "next/link";
import { useParams, useRouter } from "next/navigation";
import { FormEvent, useEffect, useMemo, useState } from "react";

import { AuthShell } from "@/components/AuthShell";
import { PasswordStrength } from "@/components/PasswordStrength";
import { TextField } from "@/components/TextField";
import { useAuth } from "@/context/AuthContext";
import {
  AuthApiError,
  getInvitePreview,
  joinInvite,
  type InvitePreview,
} from "@/lib/api";
import { passwordStrength, signupSchema } from "@/lib/validation";

export default function JoinInvitePage() {
  const router = useRouter();
  const params = useParams();
  const tokenParam = typeof params.token === "string" ? params.token : "";
  const { setSession, token, isReady } = useAuth();

  const [preview, setPreview] = useState<InvitePreview | null>(null);
  const [previewError, setPreviewError] = useState("");
  const [fullName, setFullName] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [confirmPassword, setConfirmPassword] = useState("");
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [formError, setFormError] = useState("");
  const [submitting, setSubmitting] = useState(false);

  const strength = useMemo(() => passwordStrength(password), [password]);

  useEffect(() => {
    if (isReady && token) {
      router.replace("/chat");
    }
  }, [isReady, token, router]);

  useEffect(() => {
    if (!tokenParam) {
      setPreviewError("This invite link is invalid.");
      return;
    }
    let cancelled = false;
    void getInvitePreview(tokenParam)
      .then((data) => {
        if (cancelled) return;
        setPreview(data);
        if (!data.valid) {
          setPreviewError(data.message || "This invite link is no longer valid.");
        }
      })
      .catch((err) => {
        if (cancelled) return;
        setPreviewError(
          err instanceof AuthApiError
            ? err.message
            : "Could not open this invite link."
        );
      });
    return () => {
      cancelled = true;
    };
  }, [tokenParam]);

  async function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setFormError("");

    if (!tokenParam || !preview?.valid) {
      setFormError("This invite link is no longer valid.");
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
      const response = await joinInvite(tokenParam, parsed.data);
      setSession(response);
      router.replace("/chat");
    } catch (err) {
      if (err instanceof AuthApiError) {
        if (err.fieldErrors) setErrors(err.fieldErrors);
        setFormError(
          err.status === 429
            ? err.message ||
                "Too many attempts. Please wait a minute and try again."
            : err.message
        );
      } else if (err instanceof TypeError) {
        setFormError(
          "Cannot reach the server. Make sure the backend is running on port 8080."
        );
      } else {
        setFormError("Could not join. Please try again.");
      }
    } finally {
      setSubmitting(false);
    }
  }

  if (!preview && !previewError) {
    return (
      <AuthShell
        title="Join workspace"
        subtitle="Checking invite…"
        footer={<p>Loading…</p>}
      >
        <p>Loading invite…</p>
      </AuthShell>
    );
  }

  if (previewError || !preview?.valid) {
    return (
      <AuthShell
        title="Invite unavailable"
        subtitle="This link cannot be used to join."
        footer={
          <p>
            Already have an account?{" "}
            <Link href="/login" className="text-link">
              Sign in
            </Link>
          </p>
        }
      >
        <div className="form-banner" role="alert">
          {previewError || preview?.message || "This invite link is invalid."}
        </div>
        <Link
          href="/login"
          className="btn-primary"
          style={{ display: "block", textAlign: "center" }}
        >
          Go to sign in
        </Link>
      </AuthShell>
    );
  }

  const adminLabel = preview.adminName?.trim() || "your admin";

  return (
    <AuthShell
      title="Join as a user"
      subtitle={`Create your login under ${adminLabel}. You’ll sign in as User and use their models.`}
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
          {submitting ? "Joining…" : "Join & sign in"}
        </button>
      </form>
    </AuthShell>
  );
}
