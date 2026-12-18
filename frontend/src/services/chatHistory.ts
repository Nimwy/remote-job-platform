import { apiFetch } from "../lib/api";
import type {
  AdminChatConversationDetail,
  AdminChatConversationSummary,
  PaginatedResponse,
} from "../types";

export interface AdminChatConversationListParams {
  q?: string;
  provider?: string;
  model?: string;
  prompt_profile?: string;
  mode?: string;
  degraded?: boolean;
  has_tools?: boolean;
  from?: string;
  to?: string;
  page?: number;
  page_size?: number;
}

export function listChatConversations(
  params: AdminChatConversationListParams = {},
): Promise<PaginatedResponse<AdminChatConversationSummary>> {
  const qs = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== null && value !== "") {
      qs.set(key, String(value));
    }
  }
  return apiFetch(`/admin/chat-conversations${qs.toString() ? `?${qs}` : ""}`);
}

export function getChatConversation(id: string): Promise<AdminChatConversationDetail> {
  return apiFetch(`/admin/chat-conversations/${encodeURIComponent(id)}`);
}

export function deleteChatConversation(id: string): Promise<void> {
  return apiFetch(`/admin/chat-conversations/${encodeURIComponent(id)}`, { method: "DELETE" });
}
