import type { ChatCitation, ChatHistoryMessage } from "@/types";

export const CHAT_STORAGE_KEY = "rjp:chat:v1";
export const CHAT_SESSION_COOKIE = "rjp_chat_session";
/** Số tin gần nhất gửi kèm request /api/chat (không phải giới hạn lưu localStorage). */
export const CHAT_MAX_HISTORY = 9;
export const CHAT_MAX_MESSAGE_LENGTH = 2000;

export type ChatRole = "user" | "assistant";

export type ChatMessageItem = {
  id: string;
  role: ChatRole;
  content: string;
  citations?: ChatCitation[];
};

/** Kiểm tra cookie đánh dấu phiên trình duyệt (session cookie, không có Expires). */
export function hasChatSession(): boolean {
  if (typeof document === "undefined") {
    return false;
  }
  return document.cookie
    .split(";")
    .map((part) => part.trim())
    .some((part) => part.startsWith(`${CHAT_SESSION_COOKIE}=`));
}

/**
 * Đảm bảo có session cookie. Nếu cookie không còn (trình duyệt đã tắt hẳn)
 * thì xoá lịch sử cũ trong localStorage và tạo phiên mới.
 */
export function ensureChatSession(): void {
  if (typeof document === "undefined") {
    return;
  }
  if (!hasChatSession()) {
    try {
      localStorage.removeItem(CHAT_STORAGE_KEY);
    } catch {
      // localStorage có thể bị chặn
    }
    document.cookie = `${CHAT_SESSION_COOKIE}=1; Path=/; SameSite=Lax`;
  }
}

/** Cắt còn tối đa 9 tin gần nhất để gửi làm history cho backend. */
export function trimMessages(messages: ChatMessageItem[]): ChatMessageItem[] {
  return messages.slice(-CHAT_MAX_HISTORY);
}

/** Chuẩn hoá dữ liệu localStorage: bỏ phần tử hỏng, chỉ nhận user/assistant. */
export function parseStoredMessages(raw: string | null): ChatMessageItem[] {
  if (!raw) {
    return [];
  }
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!Array.isArray(parsed)) {
      return [];
    }
    const valid: ChatMessageItem[] = [];
    for (const item of parsed) {
      if (!item || typeof item !== "object") {
        continue;
      }
      const record = item as Record<string, unknown>;
      const role = record.role;
      const content = record.content;
      if ((role !== "user" && role !== "assistant") || typeof content !== "string" || !content.trim()) {
        continue;
      }
      const citations = Array.isArray(record.citations)
        ? (record.citations as ChatCitation[]).filter(
            (citation) =>
              citation &&
              typeof citation.id === "number" &&
              typeof citation.title === "string" &&
              typeof citation.url === "string",
          )
        : undefined;
      valid.push({
        id: typeof record.id === "string" && record.id ? record.id : createMessageId(),
        role,
        content,
        ...(citations && citations.length > 0 ? { citations } : {}),
      });
    }
    return valid;
  } catch {
    return [];
  }
}

export function loadChatMessages(): ChatMessageItem[] {
  if (typeof localStorage === "undefined") {
    return [];
  }
  try {
    return parseStoredMessages(localStorage.getItem(CHAT_STORAGE_KEY));
  } catch {
    return [];
  }
}

export function saveChatMessages(messages: ChatMessageItem[]): void {
  if (typeof localStorage === "undefined") {
    return;
  }
  try {
    localStorage.setItem(CHAT_STORAGE_KEY, JSON.stringify(messages));
  } catch {
    // Bỏ qua nếu trình duyệt chặn storage
  }
}

/** Chuyển lịch sử đã lưu thành payload gửi backend (chỉ lấy 9 tin gần nhất). */
export function toHistoryPayload(messages: ChatMessageItem[]): ChatHistoryMessage[] {
  return trimMessages(messages).map((message) => ({
    role: message.role,
    content: message.content,
    ...(message.role === "assistant" && message.citations && message.citations.length > 0
      ? { citations: message.citations.slice(0, 5) }
      : {}),
  }));
}

export function createMessageId(): string {
  if (typeof crypto !== "undefined" && typeof crypto.randomUUID === "function") {
    return crypto.randomUUID();
  }
  return `${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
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
