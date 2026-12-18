"use client";

import { useCallback, useEffect, useRef, useState } from "react";

import { ApiError } from "@/lib/api";
import { createMessageId, mapHistoryMessages, type ChatMessageItem } from "@/lib/chat";
import { getChatHistory, sendChat } from "@/services/chat";

export type ChatError = {
  message: string;
  rateLimited: boolean;
};

type FailedRequest = {
  message: string;
};

export function useChat(locale: string) {
  const [messages, setMessages] = useState<ChatMessageItem[]>([]);
  const [loaded, setLoaded] = useState(false);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<ChatError | null>(null);
  const messagesRef = useRef<ChatMessageItem[]>([]);
  const loadedRef = useRef(false);
  const failedRequestRef = useRef<FailedRequest | null>(null);

  const applyMessages = useCallback((next: ChatMessageItem[]) => {
    messagesRef.current = next;
    setMessages(next);
  }, []);

  // DB là nguồn duy nhất: tải lịch sử theo cookie HttpOnly từ backend.
  useEffect(() => {
    let cancelled = false;

    async function loadHistory() {
      try {
        const response = await getChatHistory();
        if (cancelled) {
          return;
        }
        const restored = mapHistoryMessages(response?.messages);
        applyMessages(restored);
      } catch {
        if (!cancelled) {
          applyMessages([]);
        }
      } finally {
        if (!cancelled) {
          loadedRef.current = true;
          setLoaded(true);
        }
      }
    }

    void loadHistory();
    return () => {
      cancelled = true;
    };
  }, [applyMessages]);

  const requestAnswer = useCallback(
    async (message: string) => {
      setPending(true);
      setError(null);
      failedRequestRef.current = null;
      try {
        const response = await sendChat({ message, locale });
        applyMessages([
          ...messagesRef.current,
          {
            id: createMessageId(),
            role: "assistant",
            content: response.answer,
            ...(response.citations && response.citations.length > 0
              ? { citations: response.citations }
              : {}),
          },
        ]);
      } catch (caught) {
        const rateLimited = caught instanceof ApiError && caught.code === "rate_limit_exceeded";
        failedRequestRef.current = { message };
        setError({
          message: caught instanceof ApiError ? caught.message : "chat_error",
          rateLimited,
        });
      } finally {
        setPending(false);
      }
    },
    [applyMessages, locale],
  );

  const send = useCallback(
    (raw: string) => {
      const text = raw.trim();
      if (!text || pending || !loadedRef.current) {
        return false;
      }
      applyMessages([
        ...messagesRef.current,
        { id: createMessageId(), role: "user", content: text },
      ]);
      void requestAnswer(text);
      return true;
    },
    [applyMessages, pending, requestAnswer],
  );

  const retry = useCallback(() => {
    const failed = failedRequestRef.current;
    if (!failed || pending) {
      return;
    }
    void requestAnswer(failed.message);
  }, [pending, requestAnswer]);

  return {
    messages,
    loaded,
    pending,
    error,
    send,
    retry,
  };
}
