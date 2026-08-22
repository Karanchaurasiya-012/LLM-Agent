"use client";

import { useRouter } from "next/navigation";
import { useEffect } from "react";

import { useAuth } from "@/context/AuthContext";

export default function HomePage() {
  const router = useRouter();
  const { token, isReady } = useAuth();

  useEffect(() => {
    if (!isReady) return;
    router.replace(token ? "/chat" : "/login");
  }, [isReady, token, router]);

  return (
    <div className="chat-gate">
      <p>Loading LLM Agent…</p>
    </div>
  );
}
