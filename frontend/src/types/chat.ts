export type ChatRole = "user" | "assistant" | "system";

export type ChatAttachment = {
  id: string;
  originalName: string;
  contentType: string;
  sizeBytes: number;
  kind: "image" | "audio" | "video" | "document" | "other" | string;
  url?: string;
};

export type ChatMessage = {
  id: string;
  role: ChatRole;
  content: string;
  attachments?: ChatAttachment[];
  createdAt?: string;
};

export type UploadedFile = ChatAttachment;

export type Conversation = {
  id: string;
  title: string;
  projectId?: string | null;
  customModelId: string;
  providerName?: string;
  modelName?: string;
  createdAt?: string;
  updatedAt?: string;
  messages?: ChatMessage[];
};

export type ProviderModel = {
  id: string;
  ownedBy?: string;
};
