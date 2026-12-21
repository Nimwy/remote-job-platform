import type { ChatCitation, ChatHistoryMessage } from "@/types";

/** Số ký tự tối đa cho một tin nhắn chat. */
export const CHAT_MAX_MESSAGE_LENGTH = 2000;

export type ChatRole = "user" | "assistant";

export type ChatMessageItem = {
  id: string;
  role: ChatRole;
  content: string;
  citations?: ChatCitation[];
  streaming?: boolean;
};

export function createMessageId(): string {
  if (typeof crypto !== "undefined" && typeof crypto.randomUUID === "function") {
    return crypto.randomUUID();
  }
  return `${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
}

function normalizeCitations(raw: unknown): ChatCitation[] | undefined {
  if (!Array.isArray(raw)) {
    return undefined;
  }
  const valid = raw.filter(
    (citation): citation is ChatCitation =>
      Boolean(citation) &&
      typeof citation === "object" &&
      typeof (citation as ChatCitation).id === "number" &&
      typeof (citation as ChatCitation).title === "string" &&
      typeof (citation as ChatCitation).url === "string",
  );
  return valid.length > 0 ? valid : undefined;
}

/**
 * Chuyển messages tải từ DB (`GET /api/chat/history`) thành item hiển thị.
 * Bỏ entry hỏng; không lưu ở localStorage — DB là nguồn duy nhất.
 */
export function mapHistoryMessages(messages: ChatHistoryMessage[] | null | undefined): ChatMessageItem[] {
  if (!Array.isArray(messages)) {
    return [];
  }
  const items: ChatMessageItem[] = [];
  for (const message of messages) {
    if (!message || typeof message !== "object") {
      continue;
    }
    const role = message.role;
    const content = message.content;
    if ((role !== "user" && role !== "assistant") || typeof content !== "string" || !content.trim()) {
      continue;
    }
    const citations = role === "assistant" ? normalizeCitations(message.citations) : undefined;
    items.push({
      id: createMessageId(),
      role,
      content,
      ...(citations ? { citations } : {}),
    });
  }
  return items;
}

/** Ẩn widget ở khu vực HR/Admin và trang đăng nhập/đăng ký. */
export function isChatHiddenPath(pathname: string | null | undefined): boolean {
  if (!pathname) {
    return false;
  }
  const normalized = pathname.startsWith("/") ? pathname : `/${pathname}`;
  return (
    normalized === "/login" ||
    normalized === "/register" ||
    normalized === "/hr" ||
    normalized.startsWith("/hr/") ||
    normalized === "/admin" ||
    normalized.startsWith("/admin/")
  );
}
