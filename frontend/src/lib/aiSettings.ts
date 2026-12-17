import type { ChatProvider } from "@/types";

export interface ChatProviderPreset {
  baseUrl: string;
  model: string;
  requiresApiKey: boolean;
}

export const CHAT_PROVIDERS: ChatProvider[] = ["ollama", "openai", "deepseek", "gemini", "custom"];

export const CHAT_PROVIDER_PRESETS: Record<ChatProvider, ChatProviderPreset> = {
  ollama: {
    baseUrl: "http://localhost:11434/v1",
    model: "qwen2.5:3b",
    requiresApiKey: false,
  },
  openai: {
    baseUrl: "https://api.openai.com/v1",
    model: "gpt-4o-mini",
    requiresApiKey: true,
  },
  deepseek: {
    baseUrl: "https://api.deepseek.com/v1",
    model: "deepseek-chat",
    requiresApiKey: true,
  },
  gemini: {
    baseUrl: "https://generativelanguage.googleapis.com/v1beta/openai",
    model: "gemini-2.0-flash",
    requiresApiKey: true,
  },
  custom: {
    baseUrl: "",
    model: "",
    requiresApiKey: false,
  },
};

export function requiresApiKey(provider: ChatProvider): boolean {
  return CHAT_PROVIDER_PRESETS[provider].requiresApiKey;
}

/** Chữ ký cấu hình dùng để reset trạng thái "đã test thành công" khi field thay đổi. */
export function chatSettingsSignature(input: {
  provider: ChatProvider;
  baseUrl: string;
  model: string;
  apiKey: string;
}): string {
  return JSON.stringify([
    input.provider,
    input.baseUrl.trim(),
    input.model.trim(),
    input.apiKey.trim(),
  ]);
}
