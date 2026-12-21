import { ApiError, apiFetch } from "../lib/api";
import { createSseParser } from "../lib/chatStream";
import type {
  ChatCitation,
  ChatHistoryResponse,
  ChatRequestPayload,
  ChatResponse,
  ChatStreamDonePayload,
  ChatStreamStage,
} from "../types";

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

export type ChatStreamHandlers = {
  onMeta?: (payload: { conversation_id?: string | null }) => void;
  onStatus?: (payload: { stage: ChatStreamStage }) => void;
  onDelta?: (payload: { text: string }) => void;
  onReplace?: (payload: { answer: string; reason?: string | null }) => void;
  onDone?: (payload: ChatStreamDonePayload) => void;
};

async function throwApiError(res: Response): Promise<never> {
  const data = await res.json().catch(() => null);
  const code =
    (data as { error?: { code?: string } })?.error?.code ??
    (data as { code?: string })?.code ??
    "unknown_error";
  const message =
    (data as { error?: { message?: string } })?.error?.message ??
    (data as { detail?: string })?.detail ??
    "Có lỗi xảy ra";
  throw new ApiError(code, message);
}

function normalizeCitations(value: unknown): ChatCitation[] {
  if (!Array.isArray(value)) {
    return [];
  }
  return value.filter(
    (citation): citation is ChatCitation =>
      Boolean(citation) &&
      typeof citation === "object" &&
      typeof (citation as ChatCitation).id === "number" &&
      typeof (citation as ChatCitation).title === "string" &&
      typeof (citation as ChatCitation).url === "string",
  );
}

export async function streamChat(
  input: ChatRequestPayload,
  handlers: ChatStreamHandlers,
  signal?: AbortSignal,
): Promise<void> {
  const res = await fetch("/api/chat/stream", {
    method: "POST",
    credentials: "include",
    headers: {
      "Content-Type": "application/json",
      Accept: "text/event-stream, application/json",
    },
    body: JSON.stringify(input),
    signal,
  });

  if (!res.ok) {
    return throwApiError(res);
  }

  const contentType = res.headers.get("content-type") ?? "";
  if (contentType.includes("application/json")) {
    const data = (await res.json()) as ChatResponse;
    handlers.onDone?.({
      answer: data.answer,
      citations: normalizeCitations(data.citations),
      degraded: data.degraded,
      conversation_id: data.conversation_id,
      mode: null,
    });
    return;
  }

  const parser = createSseParser((event, data) => {
    let payload: unknown;
    try {
      payload = JSON.parse(data);
    } catch {
      return;
    }
    if (!payload || typeof payload !== "object") {
      return;
    }
    const record = payload as Record<string, unknown>;
    switch (event) {
      case "meta":
        handlers.onMeta?.({ conversation_id: (record.conversation_id as string | null | undefined) ?? null });
        break;
      case "status":
        if (typeof record.stage === "string") {
          handlers.onStatus?.({ stage: record.stage as ChatStreamStage });
        }
        break;
      case "delta":
        if (typeof record.text === "string" && record.text.length > 0) {
          handlers.onDelta?.({ text: record.text });
        }
        break;
      case "replace":
        if (typeof record.answer === "string") {
          handlers.onReplace?.({
            answer: record.answer,
            reason: typeof record.reason === "string" ? record.reason : null,
          });
        }
        break;
      case "done":
        handlers.onDone?.({
          answer: typeof record.answer === "string" ? record.answer : "",
          citations: normalizeCitations(record.citations),
          degraded: record.degraded === true,
          conversation_id:
            typeof record.conversation_id === "string" ? record.conversation_id : null,
          mode: typeof record.mode === "string" ? record.mode : null,
        });
        break;
      case "error": {
        const code = typeof record.code === "string" ? record.code : "chat_error";
        const message = typeof record.message === "string" ? record.message : "chat_error";
        throw new ApiError(code, message);
      }
      default:
        break;
    }
  });

  if (!res.body) {
    parser.push(await res.text());
    parser.flush();
    return;
  }

  const reader = res.body.getReader();
  const decoder = new TextDecoder();
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) {
        break;
      }
      parser.push(decoder.decode(value, { stream: true }));
    }
    parser.push(decoder.decode());
    parser.flush();
  } finally {
    reader.releaseLock();
  }
}
