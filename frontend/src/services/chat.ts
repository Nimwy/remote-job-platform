import { apiFetch } from "../lib/api";
import type { ChatRequestPayload, ChatResponse } from "../types";

export function sendChat(input: ChatRequestPayload): Promise<ChatResponse> {
  return apiFetch("/chat", {
    method: "POST",
    body: JSON.stringify(input),
  });
}
