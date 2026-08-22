"use client";

import {
  ClipboardEvent,
  DragEvent,
  FormEvent,
  KeyboardEvent,
  useEffect,
  useMemo,
  useRef,
  useState,
} from "react";

import type { ChatAttachment, ChatMessage } from "@/types/chat";
import type { CustomModel } from "@/types/models";
import { fileDownloadUrl } from "@/lib/api";
import { MarkdownContent } from "@/components/chat/MarkdownContent";
import { ShareChatModal } from "@/components/chat/ShareChatModal";

type MediaKind = "image" | "video" | "audio" | "file";

export type PendingAttachment = {
  localId: string;
  file: File;
  kind: MediaKind;
  previewUrl?: string;
};

type PreviewTarget =
  | { source: "pending"; item: PendingAttachment }
  | { source: "message"; attachment: ChatAttachment; objectUrl?: string };

type SpeechRecognitionResultLike = {
  readonly isFinal: boolean;
  readonly 0: { transcript: string };
};

type SpeechRecognitionEventLike = {
  resultIndex: number;
  results: ArrayLike<SpeechRecognitionResultLike> & { length: number };
};

type SpeechRecognitionErrorEventLike = {
  error: string;
};

type SpeechRecognitionLike = {
  continuous: boolean;
  interimResults: boolean;
  lang: string;
  maxAlternatives: number;
  onstart: (() => void) | null;
  onresult: ((event: SpeechRecognitionEventLike) => void) | null;
  onerror: ((event: SpeechRecognitionErrorEventLike) => void) | null;
  onend: (() => void) | null;
  start: () => void;
  stop: () => void;
  abort: () => void;
};

type SpeechRecognitionConstructor = new () => SpeechRecognitionLike;

type ChatMainProps = {
  messages: ChatMessage[];
  streaming: boolean;
  error: string;
  providers: CustomModel[];
  selectedProviderId: string;
  selectedModel: string;
  onSend: (content: string, files: File[]) => void;
  onGenerateImage?: (prompt: string) => void;
  onStop: () => void;
  onRegenerate?: (assistantMessageId: string) => void;
  onEditResend?: (userMessageId: string, content: string) => void;
  onRetry?: () => void;
  onDismissError?: () => void;
  onExportChat?: (mode: "download" | "copy") => void | Promise<void>;
  onOpenSettings: () => void;
  canOpenSettings?: boolean;
  disabled: boolean;
  projectName?: string | null;
  projectFileCount?: number;
  conversationId?: string | null;
  conversationTitle?: string | null;
};

function getSpeechRecognitionCtor(): SpeechRecognitionConstructor | null {
  if (typeof window === "undefined") return null;
  const w = window as Window & {
    SpeechRecognition?: SpeechRecognitionConstructor;
    webkitSpeechRecognition?: SpeechRecognitionConstructor;
  };
  return w.SpeechRecognition ?? w.webkitSpeechRecognition ?? null;
}

const MAX_FILES = 10;
const MAX_FILE_BYTES = 25 * 1024 * 1024;
const MIC_SILENCE_MS = 15_000;

const IMAGE_EXTS = new Set(["png", "jpg", "jpeg", "gif", "webp", "bmp", "heic", "heif"]);
const VIDEO_EXTS = new Set(["mp4", "mov", "mkv", "avi", "m4v", "ogv", "webm", "mpeg", "mpg", "3gp"]);
const AUDIO_EXTS = new Set([
  "mp3",
  "wav",
  "m4a",
  "ogg",
  "oga",
  "flac",
  "aac",
  "opus",
  "aiff",
  "wma",
  "weba",
]);

const ATTACH_OPTIONS: {
  kind: MediaKind;
  label: string;
  hint: string;
  accept: string;
}[] = [
  {
    kind: "image",
    label: "Image",
    hint: "PNG, JPG, WEBP, GIF",
    accept: "image/*,.png,.jpg,.jpeg,.gif,.webp,.bmp",
  },
  {
    kind: "video",
    label: "Video",
    hint: "MP4, MOV, MKV, WEBM",
    accept: "video/*,.mp4,.mov,.mkv,.avi,.m4v,.webm,.mpeg,.mpg,.3gp",
  },
  {
    kind: "audio",
    label: "Audio",
    hint: "MP3, WAV, M4A, OGG",
    accept: "audio/*,.mp3,.wav,.m4a,.ogg,.oga,.flac,.aac,.opus,.weba",
  },
  {
    kind: "file",
    label: "File",
    hint: "PDF, DOC, TXT, CSV…",
    accept:
      ".pdf,.doc,.docx,.xls,.xlsx,.ppt,.pptx,.txt,.md,.csv,.json,.xml,.html,.log,.yml,.yaml,application/pdf,text/*",
  },
];

function fileExtension(name: string) {
  const base = name.includes(".") ? name.split(".").pop() : "";
  return (base || "").toLowerCase().replace(/[^a-z0-9]/g, "");
}

async function writeClipboardText(text: string): Promise<boolean> {
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(text);
      return true;
    }
  } catch {
    // fall through
  }
  try {
    const area = document.createElement("textarea");
    area.value = text;
    area.setAttribute("readonly", "");
    area.style.position = "fixed";
    area.style.left = "-9999px";
    document.body.appendChild(area);
    area.select();
    const ok = document.execCommand("copy");
    document.body.removeChild(area);
    return ok;
  } catch {
    return false;
  }
}

export function ChatMain({
  messages,
  streaming,
  error,
  providers,
  selectedProviderId,
  selectedModel,
  onSend,
  onGenerateImage,
  onStop,
  onRegenerate,
  onEditResend,
  onRetry,
  onDismissError,
  onExportChat,
  onOpenSettings,
  canOpenSettings = true,
  disabled,
  projectName = null,
  projectFileCount = 0,
  conversationId = null,
  conversationTitle = null,
}: ChatMainProps) {
  const [draft, setDraft] = useState("");
  const [imageMode, setImageMode] = useState(false);
  const [pending, setPending] = useState<PendingAttachment[]>([]);
  const [attachError, setAttachError] = useState("");
  const [menuOpen, setMenuOpen] = useState(false);
  const [activeKind, setActiveKind] = useState<MediaKind>("file");
  const [preview, setPreview] = useState<PreviewTarget | null>(null);
  const [listening, setListening] = useState(false);
  const [speechSupported, setSpeechSupported] = useState(false);
  const [speechError, setSpeechError] = useState("");
  const [copiedMessageId, setCopiedMessageId] = useState<string | null>(null);
  const [shareOpen, setShareOpen] = useState(false);
  const [exportOpen, setExportOpen] = useState(false);
  const [editingMessageId, setEditingMessageId] = useState<string | null>(null);
  const [editDraft, setEditDraft] = useState("");
  const [exportCopied, setExportCopied] = useState(false);
  const exportMenuRef = useRef<HTMLDivElement>(null);

  const threadRef = useRef<HTMLDivElement>(null);
  const bottomRef = useRef<HTMLDivElement>(null);
  const textareaRef = useRef<HTMLTextAreaElement>(null);
  const fileInputRef = useRef<HTMLInputElement>(null);
  const menuRef = useRef<HTMLDivElement>(null);
  const recognitionRef = useRef<SpeechRecognitionLike | null>(null);
  const listeningRef = useRef(false);
  const draftBaseRef = useRef("");
  const wantListenRef = useRef(false);
  const silenceTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  useEffect(() => {
    const thread = threadRef.current;
    if (!thread) return;
    thread.scrollTop = thread.scrollHeight;
  }, [messages, streaming]);

  useEffect(() => {
    const el = textareaRef.current;
    if (!el) return;
    el.style.height = "auto";
    const fullHeight = el.scrollHeight;
    el.style.height = `${Math.min(fullHeight, 200)}px`;
    el.classList.toggle("is-scrollable", fullHeight > 200);
  }, [draft]);

  useEffect(() => {
    return () => {
      for (const item of pending) {
        if (item.previewUrl) URL.revokeObjectURL(item.previewUrl);
      }
    };
  }, [pending]);

  useEffect(() => {
    if (!menuOpen) return;

    function onPointerDown(event: MouseEvent) {
      if (!menuRef.current?.contains(event.target as Node)) {
        setMenuOpen(false);
      }
    }

    function onKeyDown(event: globalThis.KeyboardEvent) {
      if (event.key === "Escape") setMenuOpen(false);
    }

    document.addEventListener("mousedown", onPointerDown);
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.removeEventListener("mousedown", onPointerDown);
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [menuOpen]);

  useEffect(() => {
    if (!preview) return;
    function onKeyDown(event: globalThis.KeyboardEvent) {
      if (event.key === "Escape") setPreview(null);
    }
    document.addEventListener("keydown", onKeyDown);
    return () => document.removeEventListener("keydown", onKeyDown);
  }, [preview]);

  useEffect(() => {
    setSpeechSupported(Boolean(getSpeechRecognitionCtor()));
    return () => {
      wantListenRef.current = false;
      listeningRef.current = false;
      clearSilenceTimer();
      try {
        recognitionRef.current?.abort();
      } catch {
        /* ignore */
      }
      recognitionRef.current = null;
    };
  }, []);

  useEffect(() => {
    if (streaming || disabled) stopListening(true);
  }, [streaming, disabled]);

  function clearSilenceTimer() {
    if (silenceTimerRef.current != null) {
      clearTimeout(silenceTimerRef.current);
      silenceTimerRef.current = null;
    }
  }

  function armSilenceTimer() {
    clearSilenceTimer();
    silenceTimerRef.current = setTimeout(() => {
      if (!wantListenRef.current && !listeningRef.current) return;
      stopListening(true);
    }, MIC_SILENCE_MS);
  }

  const canSend = useMemo(() => {
    if (disabled || streaming || !selectedProviderId || !selectedModel) return false;
    if (imageMode) return draft.trim().length > 0 && Boolean(onGenerateImage);
    return draft.trim().length > 0 || pending.length > 0;
  }, [
    disabled,
    streaming,
    draft,
    pending.length,
    selectedProviderId,
    selectedModel,
    imageMode,
    onGenerateImage,
  ]);

  const lastUserMessageId = useMemo(() => {
    for (let i = messages.length - 1; i >= 0; i -= 1) {
      if (messages[i]?.role === "user") return messages[i].id;
    }
    return null;
  }, [messages]);

  useEffect(() => {
    if (!exportOpen) return;
    function onPointerDown(event: MouseEvent) {
      if (!exportMenuRef.current?.contains(event.target as Node)) {
        setExportOpen(false);
      }
    }
    function onKeyDown(event: globalThis.KeyboardEvent) {
      if (event.key === "Escape") setExportOpen(false);
    }
    document.addEventListener("mousedown", onPointerDown);
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.removeEventListener("mousedown", onPointerDown);
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [exportOpen]);

  useEffect(() => {
    if (streaming) {
      setEditingMessageId(null);
      setExportOpen(false);
    }
  }, [streaming]);

  async function copyMessageText(messageId: string, text: string) {
    const ok = await writeClipboardText(text);
    if (!ok) return;
    setCopiedMessageId(messageId);
    window.setTimeout(() => {
      setCopiedMessageId((current) => (current === messageId ? null : current));
    }, 1600);
  }

  const acceptForKind = useMemo(() => {
    return ATTACH_OPTIONS.find((item) => item.kind === activeKind)?.accept ?? "*/*";
  }, [activeKind]);

  function detectKind(file: File): MediaKind {
    const type = (file.type || "").toLowerCase();
    const ext = fileExtension(file.name);

    // MIME wins — prevents audio/* from slipping into the video category.
    if (type.startsWith("audio/")) return "audio";
    if (type.startsWith("video/")) return "video";
    if (type.startsWith("image/")) return "image";

    if (AUDIO_EXTS.has(ext)) return "audio";
    if (VIDEO_EXTS.has(ext)) return "video";
    if (IMAGE_EXTS.has(ext)) return "image";
    return "file";
  }

  function matchesKind(file: File, expected: MediaKind) {
    const type = (file.type || "").toLowerCase();
    const ext = fileExtension(file.name);
    const actual = detectKind(file);

    if (expected === "file") {
      // Documents only — reject media even if OS picker allows "All files".
      return (
        actual === "file" &&
        !type.startsWith("audio/") &&
        !type.startsWith("video/") &&
        !type.startsWith("image/") &&
        !AUDIO_EXTS.has(ext) &&
        !VIDEO_EXTS.has(ext) &&
        !IMAGE_EXTS.has(ext)
      );
    }

    if (expected === "video") {
      if (type.startsWith("audio/") || AUDIO_EXTS.has(ext)) return false;
      return actual === "video" || type.startsWith("video/") || VIDEO_EXTS.has(ext);
    }

    if (expected === "audio") {
      if (type.startsWith("video/") || (VIDEO_EXTS.has(ext) && !type.startsWith("audio/"))) {
        // .webm/.mp4 can be either; only allow when MIME clearly says audio.
        if (ext === "webm" || ext === "mp4") return type.startsWith("audio/");
        return false;
      }
      return actual === "audio" || type.startsWith("audio/") || AUDIO_EXTS.has(ext);
    }

    if (expected === "image") {
      if (type.startsWith("audio/") || type.startsWith("video/")) return false;
      return actual === "image" || type.startsWith("image/") || IMAGE_EXTS.has(ext);
    }

    return actual === expected;
  }

  function addFiles(fileList: FileList | File[], expectedKind?: MediaKind) {
    const incoming = Array.from(fileList);
    if (incoming.length === 0) return;

    setAttachError("");
    setPending((prev) => {
      const next = [...prev];
      for (const file of incoming) {
        if (next.length >= MAX_FILES) {
          setAttachError(`You can attach at most ${MAX_FILES} files`);
          break;
        }
        if (file.size <= 0) {
          setAttachError(`Empty file skipped: ${file.name}`);
          continue;
        }
        if (file.size > MAX_FILE_BYTES) {
          setAttachError(`Too large (max 25MB): ${file.name}`);
          continue;
        }
        if (expectedKind && !matchesKind(file, expectedKind)) {
          setAttachError(
            `Choose a ${expectedKind} file. Skipped: ${file.name}`
          );
          continue;
        }

        const duplicate = next.some(
          (item) =>
            item.file.name === file.name &&
            item.file.size === file.size &&
            item.file.lastModified === file.lastModified
        );
        if (duplicate) continue;

        const kind = expectedKind ?? detectKind(file);
        const localId = `local-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
        const needsPreview =
          kind === "image" ||
          kind === "video" ||
          kind === "audio" ||
          isPdfFile(file.name, file.type);
        const previewUrl = needsPreview
          ? URL.createObjectURL(
              isPdfFile(file.name, file.type) && file.type !== "application/pdf"
                ? new File([file], file.name, { type: "application/pdf" })
                : file
            )
          : undefined;
        next.push({ localId, file, kind, previewUrl });
      }
      return next;
    });
  }

  function openPicker(kind: MediaKind) {
    setActiveKind(kind);
    setMenuOpen(false);
    // Wait one tick so accept attribute updates before dialog opens.
    window.requestAnimationFrame(() => {
      fileInputRef.current?.click();
    });
  }

  function removePending(localId: string) {
    setPending((prev) => {
      const target = prev.find((item) => item.localId === localId);
      if (target?.previewUrl) URL.revokeObjectURL(target.previewUrl);
      return prev.filter((item) => item.localId !== localId);
    });
    setPreview((current) =>
      current?.source === "pending" && current.item.localId === localId
        ? null
        : current
    );
  }

  function stopListening(silent = false) {
    wantListenRef.current = false;
    listeningRef.current = false;
    clearSilenceTimer();
    setListening(false);
    if (!silent) setSpeechError("");
    try {
      recognitionRef.current?.stop();
    } catch {
      /* ignore */
    }
  }

  function startListening() {
    const Ctor = getSpeechRecognitionCtor();
    if (!Ctor) {
      setSpeechError("Voice input is not supported in this browser. Try Chrome or Edge.");
      return;
    }
    if (streaming || disabled) return;

    setSpeechError("");
    setMenuOpen(false);
    draftBaseRef.current = draft.trimEnd();
    wantListenRef.current = true;
    armSilenceTimer();

    try {
      recognitionRef.current?.abort();
    } catch {
      /* ignore */
    }

    const recognition = new Ctor();
    recognition.continuous = true;
    recognition.interimResults = true;
    recognition.maxAlternatives = 1;
    recognition.lang =
      (typeof navigator !== "undefined" && navigator.language) || "en-US";

    recognition.onstart = () => {
      listeningRef.current = true;
      setListening(true);
    };

    recognition.onresult = (event) => {
      let finalChunk = "";
      let interimChunk = "";
      let heard = false;
      for (let i = event.resultIndex; i < event.results.length; i += 1) {
        const result = event.results[i];
        const piece = result?.[0]?.transcript?.trim() ?? "";
        if (!piece) continue;
        heard = true;
        if (result.isFinal) finalChunk += (finalChunk ? " " : "") + piece;
        else interimChunk += (interimChunk ? " " : "") + piece;
      }

      // Any speech resets the 15s silence auto-stop.
      if (heard) armSilenceTimer();

      if (finalChunk) {
        const base = draftBaseRef.current;
        draftBaseRef.current = base ? `${base} ${finalChunk}` : finalChunk;
      }

      const live = [draftBaseRef.current, interimChunk].filter(Boolean).join(" ");
      setDraft(live);
    };

    recognition.onerror = (event) => {
      const code = event.error;
      if (code === "aborted") return;
      // Browser "no-speech" is short-lived; our 15s timer owns silence stop.
      if (code === "no-speech") return;
      if (code === "not-allowed" || code === "service-not-allowed") {
        setSpeechError("Microphone permission denied. Allow mic access and try again.");
      } else if (code === "audio-capture") {
        setSpeechError("No microphone found. Connect a mic and try again.");
      } else if (code === "network") {
        setSpeechError("Speech service network error. Check internet and retry.");
      } else {
        setSpeechError("Voice input failed. Tap the mic and try again.");
      }
      wantListenRef.current = false;
      listeningRef.current = false;
      clearSilenceTimer();
      setListening(false);
    };

    recognition.onend = () => {
      listeningRef.current = false;
      setListening(false);
      // Chrome ends sessions periodically — restart while user still wants mic on.
      if (wantListenRef.current && !streaming && !disabled) {
        window.setTimeout(() => {
          if (!wantListenRef.current) return;
          try {
            recognition.start();
          } catch {
            wantListenRef.current = false;
            clearSilenceTimer();
          }
        }, 120);
      } else {
        clearSilenceTimer();
      }
    };

    recognitionRef.current = recognition;
    try {
      recognition.start();
    } catch {
      setSpeechError("Could not start microphone. Wait a moment and try again.");
      wantListenRef.current = false;
      clearSilenceTimer();
      setListening(false);
    }
  }

  function toggleListening() {
    if (listeningRef.current || wantListenRef.current) {
      stopListening();
      return;
    }
    startListening();
  }

  function submit(event?: FormEvent) {
    event?.preventDefault();
    if (!canSend) return;
    stopListening(true);
    const content = draft.trim();
    setDraft("");
    draftBaseRef.current = "";
    setAttachError("");
    setSpeechError("");
    setMenuOpen(false);
    setPreview(null);

    if (imageMode && onGenerateImage) {
      for (const item of pending) {
        if (item.previewUrl) URL.revokeObjectURL(item.previewUrl);
      }
      setPending([]);
      onGenerateImage(content);
      return;
    }

    const files = pending.map((item) => item.file);
    for (const item of pending) {
      if (item.previewUrl) URL.revokeObjectURL(item.previewUrl);
    }
    setPending([]);
    onSend(content, files);
  }

  function onKeyDown(event: KeyboardEvent<HTMLTextAreaElement>) {
    if (event.key === "Enter" && !event.shiftKey) {
      event.preventDefault();
      submit();
    }
  }

  function onPaste(event: ClipboardEvent<HTMLTextAreaElement>) {
    const files = event.clipboardData?.files;
    if (files && files.length > 0) {
      event.preventDefault();
      addFiles(files);
    }
  }

  function onDrop(event: DragEvent<HTMLFormElement>) {
    event.preventDefault();
    if (streaming) return;
    if (event.dataTransfer.files?.length) {
      addFiles(event.dataTransfer.files);
    }
  }

  if (providers.length === 0) {
    return (
      <main className="chat-main chat-main-empty" aria-label="Chat">
        <div className="chat-canvas">
          <div className="chat-canvas-mark" aria-hidden="true" />
          <h1 className="chat-canvas-title">
            {canOpenSettings ? "Connect a model" : "Waiting for a model"}
          </h1>
          <p className="chat-canvas-copy">
            {canOpenSettings ? (
              <>
                Add an OpenAI-compatible API in Settings — OpenRouter, Ollama, or
                Gemini. Example: <code>https://openrouter.ai/api/v1</code>
              </>
            ) : (
              <>
                Your admin needs to assign a model to your account (Settings →
                Users). After that, refresh and you can chat.
              </>
            )}
          </p>
          {canOpenSettings ? (
            <button type="button" className="btn-add-model" onClick={onOpenSettings}>
              Open Settings
            </button>
          ) : null}
        </div>
      </main>
    );
  }

  const canShare =
    Boolean(conversationId) &&
    !conversationId!.startsWith("pending-") &&
    messages.length > 0;

  return (
    <main
      className={`chat-main chat-main-active ${canShare ? "has-thread-bar" : ""}`}
      aria-label="Chat"
    >
      {canShare ? (
        <div className="chat-thread-bar">
          <div className="chat-thread-bar-title" title={conversationTitle || "Chat"}>
            {conversationTitle || "Chat"}
          </div>
          <div className="chat-thread-bar-actions">
            <div className="chat-export-wrap" ref={exportMenuRef}>
              <button
                type="button"
                className="btn-share-chat"
                onClick={() => setExportOpen((open) => !open)}
                disabled={streaming}
                aria-expanded={exportOpen}
              >
                Export
              </button>
              {exportOpen ? (
                <div className="chat-export-menu" role="menu">
                  <button
                    type="button"
                    role="menuitem"
                    onClick={() => {
                      setExportOpen(false);
                      onExportChat?.("download");
                    }}
                  >
                    Download Markdown
                  </button>
                  <button
                    type="button"
                    role="menuitem"
                    onClick={() => {
                      setExportOpen(false);
                      void Promise.resolve(onExportChat?.("copy")).then(() => {
                        setExportCopied(true);
                        window.setTimeout(() => setExportCopied(false), 1600);
                      });
                    }}
                  >
                    {exportCopied ? "Copied" : "Copy Markdown"}
                  </button>
                </div>
              ) : null}
            </div>
            <button
              type="button"
              className="btn-share-chat"
              onClick={() => setShareOpen(true)}
              disabled={streaming}
            >
              Share
            </button>
          </div>
        </div>
      ) : null}
      <div className="chat-thread" ref={threadRef}>
        {messages.length === 0 ? (
          <div className="chat-welcome">
            <div className="chat-canvas-mark" aria-hidden="true" />
            {projectName ? (
              <>
                <h1 className="chat-canvas-title">{projectName}</h1>
                <p className="chat-canvas-copy">
                  {projectFileCount > 0
                    ? `Ask anything about the ${projectFileCount} file${projectFileCount === 1 ? "" : "s"} in this project.`
                    : "Add files with › on the project, then ask questions here."}
                </p>
              </>
            ) : (
              <>
                <h1 className="chat-canvas-title">How can I help?</h1>
                <p className="chat-canvas-copy">
                  Ask anything. Attach files, edit your last message, or export
                  chats as Markdown when you&apos;re ready.
                </p>
              </>
            )}
          </div>
        ) : (
          <div className="message-list">
            {messages.map((message, index) => {
              const isStreamingAssistant =
                streaming &&
                message.role === "assistant" &&
                index === messages.length - 1;

              return (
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
                          <button
                            key={attachment.id}
                            type="button"
                            className="message-attachment-card"
                            onClick={() =>
                              setPreview({ source: "message", attachment })
                            }
                          >
                            <span aria-hidden="true">
                              {kindIcon(attachment.contentType, attachment.kind)}
                            </span>
                            <span>{attachment.originalName}</span>
                            <em>Preview</em>
                          </button>
                        ))}
                      </div>
                    ) : null}
                    {(() => {
                      const visible = displayMessageContent(
                        message.content,
                        Boolean(message.attachments?.length)
                      );
                      if (!visible && !isStreamingAssistant) return null;

                      const typing = (
                        <span
                          className="typing-dots"
                          aria-label="Generating response"
                        >
                          <i />
                          <i />
                          <i />
                        </span>
                      );
                      const caret = (
                        <span className="streaming-caret" aria-hidden="true" />
                      );

                      // Assistant: Markdown + highlight (streaming-safe).
                      // User: light Markdown too (bold/lists if they paste).
                      if (message.role === "assistant") {
                        return (
                          <>
                            <MarkdownContent
                              content={visible}
                              isStreaming={isStreamingAssistant}
                              className="message-content message-content-md"
                              trailing={
                                isStreamingAssistant
                                  ? visible
                                    ? caret
                                    : typing
                                  : null
                              }
                            />
                            {!isStreamingAssistant && visible ? (
                              <div className="message-actions">
                                <button
                                  type="button"
                                  className="message-action-btn"
                                  onClick={() =>
                                    void copyMessageText(message.id, visible)
                                  }
                                >
                                  {copiedMessageId === message.id
                                    ? "Copied"
                                    : "Copy"}
                                </button>
                                {onRegenerate &&
                                index === messages.length - 1 &&
                                !streaming ? (
                                  <button
                                    type="button"
                                    className="message-action-btn"
                                    onClick={() => onRegenerate(message.id)}
                                  >
                                    Regenerate
                                  </button>
                                ) : null}
                              </div>
                            ) : null}
                          </>
                        );
                      }

                      if (editingMessageId === message.id) {
                        return (
                          <div className="message-edit-box">
                            <textarea
                              value={editDraft}
                              onChange={(event) =>
                                setEditDraft(event.target.value)
                              }
                              rows={4}
                              autoFocus
                              disabled={streaming}
                            />
                            <div className="message-actions">
                              <button
                                type="button"
                                className="message-action-btn"
                                disabled={streaming || !editDraft.trim()}
                                onClick={() => {
                                  const next = editDraft.trim();
                                  if (!next || !onEditResend) return;
                                  setEditingMessageId(null);
                                  onEditResend(message.id, next);
                                }}
                              >
                                Save & resend
                              </button>
                              <button
                                type="button"
                                className="message-action-btn"
                                disabled={streaming}
                                onClick={() => setEditingMessageId(null)}
                              >
                                Cancel
                              </button>
                            </div>
                          </div>
                        );
                      }

                      return (
                        <>
                          <MarkdownContent
                            content={visible}
                            isStreaming={false}
                            className="message-content message-content-md message-content-user"
                          />
                          {visible ? (
                            <div className="message-actions">
                              <button
                                type="button"
                                className="message-action-btn"
                                onClick={() =>
                                  void copyMessageText(message.id, visible)
                                }
                              >
                                {copiedMessageId === message.id
                                  ? "Copied"
                                  : "Copy"}
                              </button>
                              {onEditResend &&
                              message.id === lastUserMessageId &&
                              !streaming ? (
                                <button
                                  type="button"
                                  className="message-action-btn"
                                  onClick={() => {
                                    setEditingMessageId(message.id);
                                    setEditDraft(message.content || "");
                                  }}
                                >
                                  Edit
                                </button>
                              ) : null}
                            </div>
                          ) : null}
                        </>
                      );
                    })()}
                  </div>
                </article>
              );
            })}
            <div ref={bottomRef} />
          </div>
        )}
      </div>

      <div className="chat-composer-dock">
        {error ? (
          <div className="chat-error chat-error-panel" role="alert">
            <div className="chat-error-copy">
              <strong>Couldn’t complete that</strong>
              <p>{error}</p>
            </div>
            <div className="chat-error-actions">
              {onRetry && !streaming ? (
                <button
                  type="button"
                  className="btn-error-retry"
                  onClick={onRetry}
                >
                  Try again
                </button>
              ) : null}
              {onDismissError ? (
                <button
                  type="button"
                  className="btn-error-dismiss"
                  onClick={onDismissError}
                >
                  Dismiss
                </button>
              ) : null}
            </div>
          </div>
        ) : null}
        {attachError ? (
          <div className="chat-error chat-error-soft" role="status">
            {attachError}
          </div>
        ) : null}
        {speechError ? (
          <div className="chat-error chat-error-soft" role="status">
            {speechError}
          </div>
        ) : null}
        <form
          className={`chat-composer ${imageMode ? "is-image-mode" : ""}`}
          onSubmit={submit}
          onDragOver={(e) => e.preventDefault()}
          onDrop={onDrop}
        >
          <input
            ref={fileInputRef}
            type="file"
            multiple
            accept={acceptForKind}
            hidden
            onChange={(e) => {
              if (e.target.files) addFiles(e.target.files, activeKind);
              e.target.value = "";
            }}
          />

          {pending.length > 0 ? (
            <div className="composer-attachments">
              {pending.map((item) => (
                <div key={item.localId} className="composer-attachment">
                  <button
                    type="button"
                    className="composer-attachment-preview-btn"
                    onClick={() => setPreview({ source: "pending", item })}
                    title="Preview"
                  >
                    {item.kind === "image" && item.previewUrl ? (
                      // eslint-disable-next-line @next/next/no-img-element
                      <img
                        src={item.previewUrl}
                        alt=""
                        className="composer-attachment-thumb"
                      />
                    ) : (
                      <span className="composer-attachment-icon" aria-hidden="true">
                        {kindIcon(item.file.type, item.kind)}
                      </span>
                    )}
                    <span className="composer-attachment-name" title={item.file.name}>
                      {item.file.name}
                    </span>
                    <em>Preview</em>
                  </button>
                  <button
                    type="button"
                    className="composer-attachment-remove"
                    aria-label={`Remove ${item.file.name}`}
                    onClick={() => removePending(item.localId)}
                    disabled={streaming}
                  >
                    ×
                  </button>
                </div>
              ))}
            </div>
          ) : null}

          <div className="chat-composer-row">
            <div className="chat-attach-wrap" ref={menuRef}>
              <button
                type="button"
                className={`chat-attach ${menuOpen ? "is-open" : ""}`}
                onClick={() => setMenuOpen((open) => !open)}
                disabled={streaming || disabled}
                aria-label="Attach"
                aria-haspopup="menu"
                aria-expanded={menuOpen}
                title="Attach"
              >
                <PaperclipIcon />
              </button>

              {menuOpen ? (
                <div className="attach-menu" role="menu" aria-label="Attach type">
                  <p className="attach-menu-title">What do you want to upload?</p>
                  {ATTACH_OPTIONS.map((option) => (
                    <button
                      key={option.kind}
                      type="button"
                      className="attach-menu-item"
                      role="menuitem"
                      onClick={() => openPicker(option.kind)}
                    >
                      <span className="attach-menu-icon" aria-hidden="true">
                        {kindIcon("", option.kind)}
                      </span>
                      <span className="attach-menu-copy">
                        <strong>{option.label}</strong>
                        <small>{option.hint}</small>
                      </span>
                    </button>
                  ))}
                </div>
              ) : null}
            </div>

            <textarea
              ref={textareaRef}
              value={draft}
              onChange={(e) => {
                const next = e.target.value;
                setDraft(next);
                if (!listeningRef.current) draftBaseRef.current = next.trimEnd();
              }}
              onKeyDown={onKeyDown}
              onPaste={onPaste}
              placeholder={
                imageMode
                  ? "Describe the image to generate…"
                  : "Message LLM Agent…"
              }
              rows={1}
              disabled={streaming}
            />

            <div className="chat-composer-actions">
              {onGenerateImage ? (
                <button
                  type="button"
                  className={`chat-image-mode ${imageMode ? "is-active" : ""}`}
                  onClick={() => setImageMode((on) => !on)}
                  disabled={streaming || disabled}
                  aria-label={imageMode ? "Switch to chat mode" : "Switch to image generation"}
                  aria-pressed={imageMode}
                  title={imageMode ? "Image mode on — click for chat" : "Generate image"}
                >
                  <ImageGenIcon />
                </button>
              ) : null}
              {speechSupported && !streaming ? (
                <button
                  type="button"
                  className={`chat-mic ${listening ? "is-listening" : ""}`}
                  onClick={toggleListening}
                  disabled={disabled}
                  aria-label={listening ? "Stop voice input" : "Start voice input"}
                  aria-pressed={listening}
                  title={listening ? "Stop listening" : "Voice input"}
                >
                  <MicIcon />
                </button>
              ) : null}
              {streaming ? (
                <button
                  type="button"
                  className="chat-send chat-send-stop"
                  onClick={onStop}
                  aria-label="Stop generating"
                  title="Stop generating"
                >
                  <StopIcon />
                </button>
              ) : (
                <button
                  type="submit"
                  className={`chat-send ${canSend ? "is-ready" : ""}`}
                  disabled={!canSend}
                  aria-label={imageMode ? "Generate image" : "Send message"}
                  title={imageMode ? "Generate image" : "Send message"}
                >
                  <SendIcon />
                </button>
              )}
            </div>
          </div>
        </form>
        <p className="chat-composer-hint">
          {streaming
            ? "Wait for the reply to finish before sending again"
            : "Upload · Preview · Mic to type by voice"}
        </p>
      </div>

      {preview ? (
        <PreviewModal
          target={preview}
          onClose={() => setPreview(null)}
          onRemove={
            preview.source === "pending" && !streaming
              ? () => removePending(preview.item.localId)
              : undefined
          }
        />
      ) : null}

      {shareOpen && conversationId && !conversationId.startsWith("pending-") ? (
        <ShareChatModal
          conversationId={conversationId}
          conversationTitle={conversationTitle || "Chat"}
          onClose={() => setShareOpen(false)}
        />
      ) : null}
    </main>
  );
}

function PreviewModal({
  target,
  onClose,
  onRemove,
}: {
  target: PreviewTarget;
  onClose: () => void;
  onRemove?: () => void;
}) {
  const [mediaUrl, setMediaUrl] = useState("");
  const [loading, setLoading] = useState(false);
  const [loadError, setLoadError] = useState("");
  const [frameFailed, setFrameFailed] = useState(false);

  const name =
    target.source === "pending"
      ? target.item.file.name
      : target.attachment.originalName;
  const contentType =
    target.source === "pending"
      ? target.item.file.type
      : target.attachment.contentType;
  const kind: MediaKind =
    target.source === "pending"
      ? target.item.kind
      : normalizeKind(target.attachment.kind, target.attachment.contentType);
  const sizeLabel =
    target.source === "pending"
      ? formatBytes(target.item.file.size)
      : formatBytes(target.attachment.sizeBytes);
  const pdf = isPdfFile(name, contentType);
  const kindLabel = pdf ? "PDF" : kind.toUpperCase();

  useEffect(() => {
    let objectUrl = "";
    let cancelled = false;
    setLoadError("");
    setFrameFailed(false);

    if (target.source === "pending") {
      const existing = target.item.previewUrl;
      if (existing) {
        setMediaUrl(existing);
        setLoading(false);
        return;
      }

      setLoading(true);
      const file = target.item.file;
      const blob =
        pdf && file.type !== "application/pdf"
          ? new Blob([file], { type: "application/pdf" })
          : file;
      objectUrl = URL.createObjectURL(blob);
      if (!cancelled) {
        setMediaUrl(objectUrl);
        setLoading(false);
      }

      return () => {
        cancelled = true;
        if (objectUrl) URL.revokeObjectURL(objectUrl);
      };
    }

    setLoading(true);
    setMediaUrl("");

    const href = target.attachment.url
      ? target.attachment.url.startsWith("http")
        ? target.attachment.url
        : `${process.env.NEXT_PUBLIC_API_URL ?? "http://localhost:8080"}${target.attachment.url}`
      : fileDownloadUrl(target.attachment.id);
    const token = localStorage.getItem("llm_agent_access_token");

    void fetch(href, {
      headers: token ? { Authorization: `Bearer ${token}` } : {},
    })
      .then((res) => {
        if (!res.ok) throw new Error("Preview failed");
        return res.blob();
      })
      .then((blob) => {
        if (cancelled) return;
        const typed =
          pdf && blob.type !== "application/pdf"
            ? new Blob([blob], { type: "application/pdf" })
            : blob;
        objectUrl = URL.createObjectURL(typed);
        setMediaUrl(objectUrl);
      })
      .catch(() => {
        if (!cancelled) setLoadError("Could not load preview");
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });

    return () => {
      cancelled = true;
      if (objectUrl) URL.revokeObjectURL(objectUrl);
    };
  }, [target, pdf]);

  function openExternal() {
    if (!mediaUrl) return;
    window.open(mediaUrl, "_blank", "noopener,noreferrer");
  }

  return (
    <div className="preview-modal" role="dialog" aria-modal="true" aria-label="File preview">
      <button type="button" className="preview-modal-backdrop" aria-label="Close preview" onClick={onClose} />
      <div className={`preview-modal-card ${pdf ? "is-pdf" : ""}`}>
        <header className="preview-modal-header">
          <div>
            <strong>{name}</strong>
            <p>
              {kindLabel} · {sizeLabel}
            </p>
          </div>
          <div className="preview-modal-actions">
            {mediaUrl && (pdf || kind === "file") ? (
              <button type="button" className="btn-ghost-sm" onClick={openExternal}>
                Open
              </button>
            ) : null}
            {onRemove ? (
              <button type="button" className="btn-ghost-sm" onClick={onRemove}>
                Remove
              </button>
            ) : null}
            <button type="button" className="btn-primary-sm" onClick={onClose}>
              Close
            </button>
          </div>
        </header>

        <div className={`preview-modal-body ${pdf ? "is-pdf" : ""}`}>
          {loading ? <p className="preview-modal-status">Loading preview…</p> : null}
          {loadError ? <p className="preview-modal-status is-error">{loadError}</p> : null}

          {!loading && !loadError && kind === "image" && mediaUrl ? (
            // eslint-disable-next-line @next/next/no-img-element
            <img src={mediaUrl} alt={name} className="preview-media" />
          ) : null}

          {!loading && !loadError && kind === "video" && mediaUrl ? (
            <video src={mediaUrl} controls className="preview-media" />
          ) : null}

          {!loading && !loadError && kind === "audio" && mediaUrl ? (
            <audio src={mediaUrl} controls className="preview-audio" />
          ) : null}

          {!loading && !loadError && pdf && mediaUrl && !frameFailed ? (
            <iframe
              title={`Preview ${name}`}
              src={`${mediaUrl}#toolbar=1&navpanes=0`}
              className="preview-pdf-frame"
              onError={() => setFrameFailed(true)}
            />
          ) : null}

          {!loading && !loadError && pdf && mediaUrl && frameFailed ? (
            <div className="preview-file-card">
              <span aria-hidden="true">DOC</span>
              <div>
                <strong>{name}</strong>
                <p>Inline PDF preview is blocked in this browser.</p>
                <button type="button" className="btn-primary-sm" onClick={openExternal}>
                  Open PDF
                </button>
              </div>
            </div>
          ) : null}

          {!loading && !loadError && kind === "file" && !pdf ? (
            <div className="preview-file-card">
              <span aria-hidden="true">{kindIcon(contentType, kind)}</span>
              <div>
                <strong>{name}</strong>
                <p>
                  {mediaUrl
                    ? "Preview isn’t available for this file type. Use Open to view it."
                    : "Document ready to send."}
                </p>
                {mediaUrl ? (
                  <button type="button" className="btn-primary-sm" onClick={openExternal}>
                    Open file
                  </button>
                ) : null}
              </div>
            </div>
          ) : null}
        </div>
      </div>
    </div>
  );
}

function isPdfFile(name?: string, contentType?: string) {
  const type = (contentType || "").toLowerCase();
  const ext = fileExtension(name || "");
  return type.includes("pdf") || ext === "pdf";
}

function displayMessageContent(content: string, hasAttachments: boolean) {
  const raw = content ?? "";
  if (!hasAttachments) return raw;
  // Hide legacy "[Attachments: …]" lines — chips already show the files.
  return raw
    .replace(/^\s*\[Attachments:[^\]]*]\s*$/gim, "")
    .replace(/\n{3,}/g, "\n\n")
    .trim();
}

function normalizeKind(kind?: string, contentType?: string): MediaKind {
  const k = (kind || "").toLowerCase();
  const type = (contentType || "").toLowerCase();
  if (k === "image" || type.startsWith("image/")) return "image";
  if (k === "video" || type.startsWith("video/")) return "video";
  if (k === "audio" || type.startsWith("audio/")) return "audio";
  return "file";
}

function formatBytes(bytes: number) {
  if (!Number.isFinite(bytes) || bytes <= 0) return "0 B";
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

function kindIcon(contentType?: string, kind?: string) {
  const type = (contentType || "").toLowerCase();
  const k = (kind || "").toLowerCase();
  if (type.startsWith("image/") || k === "image") return "IMG";
  if (type.startsWith("audio/") || k === "audio") return "AUD";
  if (type.startsWith("video/") || k === "video") return "VID";
  if (type.includes("pdf") || k === "document" || k === "file") return "DOC";
  return "FILE";
}

function SendIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="M12 19V5M12 5l-6 6M12 5l6 6"
        stroke="currentColor"
        strokeWidth="2.2"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  );
}

function StopIcon() {
  return (
    <svg width="14" height="14" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
      <rect x="6" y="6" width="12" height="12" rx="2" />
    </svg>
  );
}

function PaperclipIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="M21 12.5 12.5 21a5 5 0 0 1-7.1-7.1L14.2 5.1a3.5 3.5 0 0 1 5 5L10.4 18.9a2 2 0 1 1-2.8-2.8l8.1-8.1"
        stroke="currentColor"
        strokeWidth="1.8"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  );
}

function MicIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="M12 3a3 3 0 0 0-3 3v6a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3Z"
        stroke="currentColor"
        strokeWidth="1.9"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
      <path
        d="M5 11a7 7 0 0 0 14 0M12 18v3"
        stroke="currentColor"
        strokeWidth="1.9"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  );
}

function ImageGenIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <rect
        x="3"
        y="5"
        width="18"
        height="14"
        rx="2.5"
        stroke="currentColor"
        strokeWidth="1.8"
      />
      <circle cx="9" cy="10" r="1.6" stroke="currentColor" strokeWidth="1.6" />
      <path
        d="m7.5 16 3.2-3.2a1.2 1.2 0 0 1 1.7 0L16 16l1.3-1.3a1.2 1.2 0 0 1 1.7 0L21 16.5"
        stroke="currentColor"
        strokeWidth="1.8"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  );
}
