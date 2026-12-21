// @vitest-environment jsdom
import { act, renderHook, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { ApiError } from "@/lib/api";
import type { ChatStreamHandlers } from "@/services/chat";

const { getChatHistory, streamChat } = vi.hoisted(() => ({
  getChatHistory: vi.fn(),
  streamChat: vi.fn(),
}));

vi.mock("../services/chat", () => ({
  getChatHistory: () => getChatHistory(),
  streamChat: (input: unknown, handlers: ChatStreamHandlers, signal?: AbortSignal) =>
    streamChat(input, handlers, signal),
}));

import { useChat } from "./useChat";

afterEach(() => {
  vi.clearAllMocks();
});

describe("useChat streaming", () => {
  it("renders status, accumulates delta, applies replace and final done", async () => {
    getChatHistory.mockResolvedValue({ messages: [] });
    let handlers: ChatStreamHandlers | null = null;
    let resolveStream!: () => void;
    streamChat.mockImplementation((_input: unknown, nextHandlers: ChatStreamHandlers) => {
      handlers = nextHandlers;
      return new Promise<void>((resolve) => {
        resolveStream = resolve;
      });
    });

    const { result } = renderHook(() => useChat("vi"));
    await waitFor(() => expect(result.current.loaded).toBe(true));

    act(() => {
      result.current.send("Tìm Java");
    });
    await waitFor(() => expect(result.current.pending).toBe(true));

    act(() => {
      handlers?.onStatus?.({ stage: "thinking" });
      handlers?.onDelta?.({ text: "Xin " });
      handlers?.onDelta?.({ text: "chào" });
    });
    await waitFor(() => expect(result.current.messages.at(-1)?.content).toBe("Xin chào"));
    expect(result.current.pendingStatus).toBe("thinking");
    expect(result.current.messages.at(-1)?.streaming).toBe(true);

    act(() => {
      handlers?.onReplace?.({ answer: "Xin chào!", reason: "raw_dump" });
    });
    await waitFor(() => expect(result.current.messages.at(-1)?.content).toBe("Xin chào!"));

    act(() => {
      handlers?.onDone?.({
        answer: "Xin chào!",
        citations: [{ id: 7, title: "Test Job", url: "/jobs/test-job-7" }],
        degraded: false,
        conversation_id: "c1",
        mode: "RAG",
      });
      resolveStream();
    });

    await waitFor(() => expect(result.current.pending).toBe(false));
    const last = result.current.messages.at(-1);
    expect(last?.content).toBe("Xin chào!");
    expect(last?.streaming).toBe(false);
    expect(last?.citations).toEqual([{ id: 7, title: "Test Job", url: "/jobs/test-job-7" }]);
    expect(result.current.messages).toHaveLength(2);
  });

  it("removes partial assistant and retries without duplicating user message", async () => {
    getChatHistory.mockResolvedValue({ messages: [] });
    let handlers: ChatStreamHandlers | null = null;
    streamChat
      .mockRejectedValueOnce(new ApiError("rate_limit_exceeded", "too fast"))
      .mockImplementationOnce((_input: unknown, nextHandlers: ChatStreamHandlers) => {
        handlers = nextHandlers;
        nextHandlers.onDone?.({
          answer: "Thành công",
          citations: [],
          degraded: false,
          conversation_id: "c1",
          mode: "RAG",
        });
        return Promise.resolve();
      });

    const { result } = renderHook(() => useChat("vi"));
    await waitFor(() => expect(result.current.loaded).toBe(true));

    act(() => {
      result.current.send("Tìm Java");
    });
    await waitFor(() => expect(result.current.pending).toBe(false));
    expect(result.current.error?.rateLimited).toBe(true);
    expect(result.current.messages).toHaveLength(1);
    expect(result.current.messages[0]?.role).toBe("user");

    act(() => {
      result.current.retry();
    });
    await waitFor(() => expect(result.current.pending).toBe(false));
    await waitFor(() => expect(result.current.messages.at(-1)?.content).toBe("Thành công"));
    expect(result.current.messages).toHaveLength(2);
    expect(result.current.error).toBeNull();
    expect(handlers).not.toBeNull();
  });
});
