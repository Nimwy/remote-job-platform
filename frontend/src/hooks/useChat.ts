"use client";

import { useCallback, useEffect, useRef, useState } from "react";

import { ApiError } from "@/lib/api";
import { createMessageId, mapHistoryMessages, type ChatMessageItem } from "@/lib/chat";
import { getChatHistory, streamChat } from "@/services/chat";
import type { ChatStreamStage } from "@/types";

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
  const [pendingStatus, setPendingStatus] = useState<ChatStreamStage | null>(null);
  const [error, setError] = useState<ChatError | null>(null);
  const messagesRef = useRef<ChatMessageItem[]>([]);
  const loadedRef = useRef(false);
  const failedRequestRef = useRef<FailedRequest | null>(null);
  const abortRef = useRef<AbortController | null>(null);

  const applyMessages = useCallback((next: ChatMessageItem[]) => {
    messagesRef.current = next;
    setMessages(next);
  }, []);

  const updateMessages = useCallback(
    (updater: (current: ChatMessageItem[]) => ChatMessageItem[]) => {
      const next = updater(messagesRef.current);
      messagesRef.current = next;
      setMessages(next);
    },
    [],
  );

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

  useEffect(() => {
    return () => {
      abortRef.current?.abort();
    };
  }, []);

  const requestAnswer = useCallback(
    async (message: string) => {
      const controller = new AbortController();
      abortRef.current = controller;
      setPending(true);
      setPendingStatus(null);
      setError(null);
      failedRequestRef.current = null;

      let assistantId: string | null = null;
      const ensureAssistant = () => {
        if (!assistantId) {
          assistantId = createMessageId();
          const id = assistantId;
          updateMessages((current) => [
            ...current,
            { id, role: "assistant", content: "", streaming: true },
          ]);
        }
        return assistantId;
      };
      const removeAssistant = () => {
        if (!assistantId) {
          return;
        }
        const id = assistantId;
        updateMessages((current) => current.filter((item) => item.id !== id));
      };

      try {
        await streamChat(
          { message, locale },
          {
            onStatus: (payload) => {
              setPendingStatus(payload.stage);
            },
            onDelta: (payload) => {
              if (!payload.text) {
                return;
              }
              const id = ensureAssistant();
              updateMessages((current) =>
                current.map((item) =>
                  item.id === id
                    ? { ...item, content: item.content + payload.text, streaming: true }
                    : item,
                ),
              );
            },
            onReplace: (payload) => {
              const id = ensureAssistant();
              updateMessages((current) =>
                current.map((item) =>
                  item.id === id ? { ...item, content: payload.answer } : item,
                ),
              );
            },
            onDone: (payload) => {
              const id = ensureAssistant();
              updateMessages((current) =>
                current.map((item) =>
                  item.id === id
                    ? {
                        ...item,
                        content: payload.answer,
                        streaming: false,
                        ...(payload.citations && payload.citations.length > 0
                          ? { citations: payload.citations }
                          : {}),
                      }
                    : item,
                ),
              );
              setPendingStatus(null);
            },
          },
          controller.signal,
        );
      } catch (caught) {
        removeAssistant();
        if (caught instanceof DOMException && caught.name === "AbortError") {
          return;
        }
        const rateLimited =
          caught instanceof ApiError && caught.code === "rate_limit_exceeded";
        failedRequestRef.current = { message };
        setError({
          message: caught instanceof ApiError ? caught.message : "chat_error",
          rateLimited,
        });
      } finally {
        if (abortRef.current === controller) {
          abortRef.current = null;
        }
        setPending(false);
        setPendingStatus(null);
      }
    },
    [locale, updateMessages],
  );

  const send = useCallback(
    (raw: string) => {
      const text = raw.trim();
      if (!text || pending || !loadedRef.current) {
        return false;
      }
      updateMessages((current) => [
        ...current,
        { id: createMessageId(), role: "user", content: text },
      ]);
      void requestAnswer(text);
      return true;
    },
    [pending, requestAnswer, updateMessages],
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
    pendingStatus,
    error,
    send,
    retry,
  };
}
