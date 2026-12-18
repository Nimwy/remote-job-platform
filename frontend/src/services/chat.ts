import { apiFetch } from "../lib/api";
import type { ChatHistoryResponse, ChatRequestPayload, ChatResponse } from "../types";

export function sendChat(input: ChatRequestPayload): Promise<ChatResponse> {
  return apiFetch("/chat", {
    method: "POST",
    body: JSON.stringify(input),
  });
}

export function getChatHistory(): Promise<ChatHistoryResponse> {
  return apiFetch("/chat/history", {
    method: "GET",
    cache: "no-store",
  });
}
