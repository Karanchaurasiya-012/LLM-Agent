export type CustomModel = {
  id: string;
  name: string;
  baseUrl: string;
  hasApiKey: boolean;
  createdAt?: string;
  updatedAt?: string;
};

export type CustomModelInput = {
  name: string;
  baseUrl: string;
  apiKey?: string;
};
