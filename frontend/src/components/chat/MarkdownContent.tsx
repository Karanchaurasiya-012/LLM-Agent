"use client";

import {
  isValidElement,
  memo,
  useCallback,
  useMemo,
  useRef,
  useState,
  type ReactNode,
} from "react";
import ReactMarkdown from "react-markdown";
import remarkGfm from "remark-gfm";
import rehypeHighlight from "rehype-highlight";
import type { Components } from "react-markdown";
import "highlight.js/styles/github.css";

type MarkdownContentProps = {
  content: string;
  /** While streaming, incomplete fences are closed so preview stays stable. */
  isStreaming?: boolean;
  className?: string;
  trailing?: ReactNode;
};

/**
 * Close unclosed ``` fences / basic incomplete markers so streaming Markdown
 * does not explode the layout mid-token.
 */
export function prepareMarkdownForRender(
  content: string,
  isStreaming: boolean
): string {
  if (!content) return "";
  if (!isStreaming) return content;

  let text = content;

  const fenceMatches = text.match(/^ {0,3}```/gm);
  if (fenceMatches && fenceMatches.length % 2 === 1) {
    text += "\n```";
  }

  return text;
}

/** Pull plain text out of nested React nodes (highlighted spans, arrays, etc.). */
export function reactNodeToPlainText(node: ReactNode): string {
  if (node == null || typeof node === "boolean") return "";
  if (typeof node === "string" || typeof node === "number") return String(node);
  if (Array.isArray(node)) return node.map(reactNodeToPlainText).join("");
  if (isValidElement<{ children?: ReactNode }>(node)) {
    return reactNodeToPlainText(node.props.children);
  }
  return "";
}

function CodeBlock({
  className,
  children,
}: {
  className?: string;
  children?: ReactNode;
}) {
  const [copied, setCopied] = useState(false);
  const codeRef = useRef<HTMLElement>(null);
  const language =
    /language-([\w#+-]+)/.exec(className || "")?.[1]?.toLowerCase() || "code";

  const codeText = useMemo(
    () => reactNodeToPlainText(children).replace(/\n$/, ""),
    [children]
  );

  const onCopy = useCallback(async () => {
    // Prefer live DOM text (works with highlight.js spans); fall back to tree walk.
    const fromDom = codeRef.current?.innerText ?? codeRef.current?.textContent ?? "";
    const text = (fromDom || codeText).replace(/\n$/, "");
    if (!text) return;

    try {
      if (navigator.clipboard?.writeText) {
        await navigator.clipboard.writeText(text);
      } else {
        // Fallback for older / restricted contexts
        const ta = document.createElement("textarea");
        ta.value = text;
        ta.setAttribute("readonly", "");
        ta.style.position = "fixed";
        ta.style.left = "-9999px";
        document.body.appendChild(ta);
        ta.select();
        document.execCommand("copy");
        document.body.removeChild(ta);
      }
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1600);
    } catch {
      setCopied(false);
    }
  }, [codeText]);

  return (
    <div className="md-code-block">
      <div className="md-code-toolbar">
        <span className="md-code-lang">{language}</span>
        <button
          type="button"
          className="md-code-copy"
          onClick={onCopy}
          aria-label="Copy code"
        >
          {copied ? "Copied" : "Copy"}
        </button>
      </div>
      <pre className={className}>
        <code ref={codeRef} className={className}>
          {children}
        </code>
      </pre>
    </div>
  );
}

const markdownComponents: Components = {
  a: ({ href, children }) => (
    <a href={href} target="_blank" rel="noopener noreferrer">
      {children}
    </a>
  ),
  pre: ({ children }) => <>{children}</>,
  code: ({ className, children, ...props }) => {
    const plain = reactNodeToPlainText(children);
    const isBlock =
      Boolean(className?.includes("language-")) || plain.includes("\n");
    if (isBlock) {
      return <CodeBlock className={className}>{children}</CodeBlock>;
    }
    return (
      <code className="md-inline-code" {...props}>
        {children}
      </code>
    );
  },
  table: ({ children }) => (
    <div className="md-table-wrap">
      <table>{children}</table>
    </div>
  ),
};

function MarkdownContentInner({
  content,
  isStreaming = false,
  className,
  trailing,
}: MarkdownContentProps) {
  const prepared = useMemo(
    () => prepareMarkdownForRender(content, isStreaming),
    [content, isStreaming]
  );

  const rehypePlugins = useMemo(
    () => (isStreaming ? [] : [rehypeHighlight]),
    [isStreaming]
  );

  if (!prepared && !trailing) return null;

  return (
    <div className={className ? `markdown-body ${className}` : "markdown-body"}>
      {prepared ? (
        <ReactMarkdown
          remarkPlugins={[remarkGfm]}
          rehypePlugins={rehypePlugins}
          components={markdownComponents}
        >
          {prepared}
        </ReactMarkdown>
      ) : null}
      {trailing}
    </div>
  );
}

export const MarkdownContent = memo(MarkdownContentInner);
