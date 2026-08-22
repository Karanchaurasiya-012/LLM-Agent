export type MemoryEntry = {
  id: string;
  content: string;
  createdAt?: string;
  updatedAt?: string;
};

export type MemoryProfile = {
  enabled: boolean;
  entries: MemoryEntry[];
  maxEntries: number;
  maxContentLength: number;
};
