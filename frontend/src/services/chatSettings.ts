import { apiFetch } from "../lib/api";
import type {
  ChatSettingsRequest,
  ChatSettingsResponse,
  ChatSettingsTestResponse,
} from "../types";

export function getChatSettings(): Promise<ChatSettingsResponse> {
  return apiFetch("/admin/chat-settings");
}

export function testChatSettings(input: ChatSettingsRequest): Promise<ChatSettingsTestResponse> {
  return apiFetch("/admin/chat-settings/test", {
    method: "POST",
    body: JSON.stringify(input),
  });
}

export function saveChatSettings(input: ChatSettingsRequest): Promise<ChatSettingsResponse> {
  return apiFetch("/admin/chat-settings", {
    method: "PUT",
    body: JSON.stringify(input),
  });
}

export function resetChatSettings(): Promise<ChatSettingsResponse> {
  return apiFetch("/admin/chat-settings", { method: "DELETE" });
}
