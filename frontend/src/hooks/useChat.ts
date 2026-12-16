"use client";

import { useCallback, useEffect, useRef, useState } from "react";

import { ApiError } from "@/lib/api";
import {
  CHAT_STORAGE_KEY,
  createMessageId,
  ensureChatSession,
  loadChatMessages,
  saveChatMessages,
  toHistoryPayload,
  trimMessages,
  type ChatMessageItem,
} from "@/lib/chat";
import { sendChat } from "@/services/chat";
import type { ChatHistoryMessage } from "@/types";

export type ChatError = {
  message: string;
  rateLimited: boolean;
};

type FailedRequest = {
  message: string;
  history: ChatHistoryMessage[];
};

export function useChat(locale: string) {
  const [messages, setMessages] = useState<ChatMessageItem[]>([]);
  const [loaded, setLoaded] = useState(false);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<ChatError | null>(null);
  const messagesRef = useRef<ChatMessageItem[]>([]);
  const failedRequestRef = useRef<FailedRequest | null>(null);

  const applyMessages = useCallback((next: ChatMessageItem[]) => {
    const trimmed = trimMessages(next);
    messagesRef.current = trimmed;
    setMessages(trimmed);
    saveChatMessages(trimmed);
  }, []);

  // Khởi tạo phiên trình duyệt: không có session cookie → xoá lịch sử cũ.
  useEffect(() => {
    ensureChatSession();
    const stored = loadChatMessages();
    messagesRef.current = stored;
    setMessages(stored);
    setLoaded(true);

    function onStorage(event: StorageEvent) {
      if (event.key !== CHAT_STORAGE_KEY) {
        return;
      }
      const synced = loadChatMessages();
      messagesRef.current = synced;
      setMessages(synced);
    }

    window.addEventListener("storage", onStorage);
    return () => window.removeEventListener("storage", onStorage);
  }, []);

  const requestAnswer = useCallback(
    async (message: string, history: ChatHistoryMessage[]) => {
      setPending(true);
      setError(null);
      failedRequestRef.current = null;
      try {
        const response = await sendChat({ message, locale, history });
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
        failedRequestRef.current = { message, history };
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
      if (!text || pending) {
        return false;
      }
      const history = toHistoryPayload(messagesRef.current);
      applyMessages([
        ...messagesRef.current,
        { id: createMessageId(), role: "user", content: text },
      ]);
      void requestAnswer(text, history);
      return true;
    },
    [applyMessages, pending, requestAnswer],
  );

  const retry = useCallback(() => {
    const failed = failedRequestRef.current;
    if (!failed || pending) {
      return;
    }
    void requestAnswer(failed.message, failed.history);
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
