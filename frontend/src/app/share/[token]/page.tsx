"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { useEffect, useState } from "react";

import { MarkdownContent } from "@/components/chat/MarkdownContent";
import { AuthApiError, getSharedConversation } from "@/lib/api";
import type { ChatMessage } from "@/types/chat";

export default function SharedChatPage() {
  const params = useParams<{ token: string }>();
  const token = typeof params?.token === "string" ? params.token : "";

  const [title, setTitle] = useState("Shared chat");
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");

  useEffect(() => {
    if (!token) {
      setLoading(false);
      setError("Invalid share link");
      return;
    }

    let cancelled = false;
    setLoading(true);
    setError("");

    void getSharedConversation(token)
      .then((data) => {
        if (cancelled) return;
        setTitle(data.title || "Shared chat");
        setMessages(Array.isArray(data.messages) ? data.messages : []);
      })
      .catch((err) => {
        if (cancelled) return;
        setError(
          err instanceof AuthApiError
            ? err.message
            : "This shared chat is unavailable"
        );
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });

    return () => {
      cancelled = true;
    };
  }, [token]);

  return (
    <div className="share-page">
      <header className="share-page-header">
        <div className="share-page-brand">
          <span className="chat-brand-mark" aria-hidden="true" />
          <span>LLM Agent</span>
        </div>
        <span className="share-page-badge">Read-only share</span>
      </header>

      <main className="share-page-main">
        {loading ? (
          <p className="share-page-status">Loading shared chat…</p>
        ) : error ? (
          <div className="share-page-empty">
            <h1>Link unavailable</h1>
            <p>{error}</p>
            <Link href="/login" className="btn-share-primary">
              Go to LLM Agent
            </Link>
          </div>
        ) : (
          <>
            <div className="share-page-title-block">
              <h1>{title}</h1>
              <p>Anyone with this link can view the conversation below.</p>
            </div>
            {messages.length === 0 ? (
              <p className="share-page-status">This shared chat has no messages.</p>
            ) : (
              <div className="message-list share-page-messages">
                {messages.map((message) => (
                  <article
                    key={message.id}
                    className={`message-row message-${message.role}`}
                  >
                    <div className="message-avatar" aria-hidden="true">
                      {message.role === "assistant" ? "L" : "U"}
                    </div>
                    <div className="message-bubble">
                      <p className="message-role">
                        {message.role === "assistant" ? "LLM Agent" : "You"}
                      </p>
                      {message.attachments && message.attachments.length > 0 ? (
                        <div className="message-attachments">
                          {message.attachments.map((attachment) => (
                            <div
                              key={attachment.id}
                              className="message-attachment-card is-static"
                            >
                              <span>{attachment.originalName}</span>
                              <em>Attachment</em>
                            </div>
                          ))}
                        </div>
                      ) : null}
                      {message.content ? (
                        <MarkdownContent
                          content={message.content}
                          isStreaming={false}
                          className={`message-content message-content-md ${
                            message.role === "user"
                              ? "message-content-user"
                              : ""
                          }`}
                        />
                      ) : null}
                    </div>
                  </article>
                ))}
              </div>
            )}
          </>
        )}
      </main>

      <footer className="share-page-footer">
        <Link href="/login">Sign in to LLM Agent</Link>
      </footer>
    </div>
  );
}
