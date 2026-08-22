import type { ChatMessage } from "@/types/chat";

export function buildChatMarkdown(
  title: string,
  messages: ChatMessage[],
  modelName?: string | null
): string {
  const safeTitle = (title || "Chat").replace(/\n/g, " ").replace(/#/g, "");
  const lines: string[] = [`# ${safeTitle}`, ""];
  if (modelName?.trim()) {
    lines.push(`_Model: ${modelName.trim()}_`, "");
  }

  for (const message of messages) {
    const role = message.role === "assistant" ? "Assistant" : "You";
    lines.push(`## ${role}`, "");
    const content = (message.content || "").trim();
    if (content) {
      lines.push(content, "");
    }
    if (message.attachments?.length) {
      lines.push("Attachments:");
      for (const file of message.attachments) {
        lines.push(`- ${file.originalName || "file"}`);
      }
      lines.push("");
    }
  }

  return `${lines.join("\n").trim()}\n`;
}

export function downloadMarkdownFile(filename: string, markdown: string) {
  const blob = new Blob([markdown], { type: "text/markdown;charset=utf-8" });
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement("a");
  anchor.href = url;
  anchor.download = filename.endsWith(".md") ? filename : `${filename}.md`;
  document.body.appendChild(anchor);
  anchor.click();
  document.body.removeChild(anchor);
  URL.revokeObjectURL(url);
}
