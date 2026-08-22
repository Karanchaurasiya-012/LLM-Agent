export type ProjectFile = {
  id: string;
  originalName: string;
  contentType: string;
  sizeBytes: number;
  kind: string;
  projectId?: string;
  url?: string;
};

export type Project = {
  id: string;
  name: string;
  description?: string;
  fileCount: number;
  files?: ProjectFile[];
  createdAt?: string;
  updatedAt?: string;
};
