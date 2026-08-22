"use client";

import Link from "next/link";
import { type ReactNode } from "react";

type AuthShellProps = {
  title: string;
  subtitle: string;
  children: ReactNode;
  footer: ReactNode;
};

export function AuthShell({ title, subtitle, children, footer }: AuthShellProps) {
  return (
    <div className="auth-page">
      <div className="auth-atmosphere" aria-hidden="true">
        <div className="orb orb-a" />
        <div className="orb orb-b" />
        <div className="grid-fade" />
      </div>

      <header className="auth-top">
        <Link href="/" className="brand" aria-label="LLM Agent home">
          <span className="brand-mark" aria-hidden="true" />
          <span className="brand-name">LLM Agent</span>
        </Link>
      </header>

      <main className="auth-main">
        <section className="auth-panel" aria-labelledby="auth-heading">
          <p className="auth-kicker">AI conversation workspace</p>
          <h1 id="auth-heading" className="auth-title">
            {title}
          </h1>
          <p className="auth-subtitle">{subtitle}</p>
          {children}
          <div className="auth-footer">{footer}</div>
        </section>
      </main>
    </div>
  );
}
