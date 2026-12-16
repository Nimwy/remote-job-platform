"use client";

import { useEffect, useRef, useState, type KeyboardEvent } from "react";
import { useTranslations } from "next-intl";

import { ChatMessage } from "@/components/chat/ChatMessage";
import { CHAT_MAX_MESSAGE_LENGTH, type ChatMessageItem } from "@/lib/chat";
import type { ChatError } from "@/components/chat/useChat";

export function ChatPanel({
  messages,
  pending,
  error,
  onSend,
  onRetry,
  onMinimize,
}: {
  messages: ChatMessageItem[];
  pending: boolean;
  error: ChatError | null;
  onSend: (text: string) => boolean;
  onRetry: () => void;
  onMinimize: () => void;
}) {
  const t = useTranslations("chat");
  const [input, setInput] = useState("");
  const scrollRef = useRef<HTMLDivElement | null>(null);
  const inputRef = useRef<HTMLTextAreaElement | null>(null);

  useEffect(() => {
    inputRef.current?.focus();
  }, []);

  useEffect(() => {
    const node = scrollRef.current;
    if (node) {
      node.scrollTop = node.scrollHeight;
    }
  }, [messages, pending, error]);

  function submit() {
    if (pending || !input.trim()) {
      return;
    }
    if (onSend(input)) {
      setInput("");
    }
  }

  function onKeyDown(event: KeyboardEvent<HTMLTextAreaElement>) {
    if (event.key === "Enter" && !event.shiftKey) {
      if (event.nativeEvent.isComposing) {
        return;
      }
      event.preventDefault();
      submit();
    }
  }

  function sendSuggestion(text: string) {
    if (!pending) {
      onSend(text);
    }
  }

  const suggestions = [t("suggestion1"), t("suggestion2"), t("suggestion3")];
  const errorText = error?.rateLimited ? t("rateLimited") : t("error");

  return (
    <section
      role="dialog"
      aria-label={t("title")}
      className="fixed inset-0 z-50 flex h-full w-full flex-col overflow-hidden bg-slate-50 shadow-2xl sm:inset-auto sm:bottom-24 sm:right-5 sm:h-[560px] sm:w-[380px] sm:max-h-[calc(100vh-7rem)] sm:rounded-2xl"
    >
      <header className="flex items-center gap-3 bg-gradient-to-r from-blue-600 to-indigo-600 px-4 py-3 text-white">
        <div className="relative flex h-10 w-10 shrink-0 items-center justify-center rounded-full bg-white/20 text-sm font-bold">
          AI
          <span
            aria-hidden="true"
            className="absolute -bottom-0.5 -right-0.5 h-3 w-3 rounded-full border-2 border-blue-600 bg-emerald-400"
          />
        </div>
        <div className="min-w-0 flex-1">
          <h2 className="truncate text-sm font-semibold">{t("title")}</h2>
          <p className="text-xs text-blue-100">{t("online")}</p>
        </div>
        <button
          type="button"
          onClick={onMinimize}
          aria-label={t("minimize")}
          className="flex h-8 w-8 items-center justify-center rounded-full text-white/90 transition hover:bg-white/15"
        >
          <svg aria-hidden="true" viewBox="0 0 24 24" className="h-5 w-5" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round">
            <path d="M5 12h14" />
          </svg>
        </button>
      </header>

      <div ref={scrollRef} className="flex-1 space-y-3 overflow-y-auto px-4 py-4">
        {messages.length === 0 ? (
          <div className="flex flex-col items-start gap-2">
            <span className="px-1 text-[11px] font-medium text-slate-400">
              {t("assistantLabel")}
            </span>
            <div className="max-w-[90%] rounded-2xl rounded-bl-sm border border-slate-200 bg-white px-3.5 py-2 text-sm text-slate-700 shadow-sm">
              {t("welcome")}
            </div>
            <div className="mt-1 flex flex-wrap gap-2">
              {suggestions.map((suggestion) => (
                <button
                  key={suggestion}
                  type="button"
                  disabled={pending}
                  onClick={() => sendSuggestion(suggestion)}
                  className="rounded-full border border-blue-200 bg-white px-3 py-1 text-xs font-medium text-blue-700 transition hover:bg-blue-50 disabled:opacity-60"
                >
                  {suggestion}
                </button>
              ))}
            </div>
          </div>
        ) : (
          messages.map((message) => <ChatMessage key={message.id} message={message} />)
        )}

        {pending ? (
          <div className="flex flex-col items-start">
            <span className="mb-1 px-1 text-[11px] font-medium text-slate-400">
              {t("assistantLabel")}
            </span>
            <div
              aria-label={t("thinking")}
              className="flex items-center gap-1.5 rounded-2xl rounded-bl-sm border border-slate-200 bg-white px-3.5 py-3 shadow-sm"
            >
              <span className="h-1.5 w-1.5 animate-bounce rounded-full bg-slate-400 [animation-delay:-0.3s]" />
              <span className="h-1.5 w-1.5 animate-bounce rounded-full bg-slate-400 [animation-delay:-0.15s]" />
              <span className="h-1.5 w-1.5 animate-bounce rounded-full bg-slate-400" />
            </div>
          </div>
        ) : null}

        {error ? (
          <div
            role="alert"
            className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-red-200 bg-red-50 px-3 py-2 text-xs text-red-700"
          >
            <span>{errorText}</span>
            <button
              type="button"
              onClick={onRetry}
              disabled={pending}
              className="rounded-md bg-red-600 px-2.5 py-1 text-xs font-medium text-white hover:bg-red-700 disabled:opacity-60"
            >
              {t("retry")}
            </button>
          </div>
        ) : null}
      </div>

      <form
        onSubmit={(event) => {
          event.preventDefault();
          submit();
        }}
        className="flex items-end gap-2 border-t border-slate-200 bg-white px-3 py-3"
      >
        <textarea
          ref={inputRef}
          value={input}
          onChange={(event) => setInput(event.target.value)}
          onKeyDown={onKeyDown}
          rows={1}
          maxLength={CHAT_MAX_MESSAGE_LENGTH}
          placeholder={t("placeholder")}
          aria-label={t("placeholder")}
          className="max-h-28 min-h-10 flex-1 resize-none rounded-xl border border-slate-300 bg-slate-50 px-3 py-2 text-sm text-slate-900 outline-none transition placeholder:text-slate-400 focus:border-blue-500 focus:bg-white focus:ring-2 focus:ring-blue-100"
        />
        <button
          type="submit"
          disabled={pending || !input.trim()}
          aria-label={t("send")}
          className="flex h-10 w-10 shrink-0 items-center justify-center rounded-full bg-blue-600 text-white transition hover:bg-blue-700 disabled:cursor-not-allowed disabled:opacity-50"
        >
          <svg aria-hidden="true" viewBox="0 0 24 24" className="h-5 w-5" fill="currentColor">
            <path d="M3.4 20.4l17.45-7.48a1 1 0 0 0 0-1.84L3.4 3.6a.8.8 0 0 0-1.1.9L4 11l9 1-9 1-1.7 6.5a.8.8 0 0 0 1.1.9Z" />
          </svg>
        </button>
      </form>
    </section>
  );
}
