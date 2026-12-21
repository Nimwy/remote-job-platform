"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { useLocale } from "next-intl";

import { ChatLauncher } from "@/components/chat/ChatLauncher";
import { ChatPanel } from "@/components/chat/ChatPanel";
import { useChat } from "@/hooks/useChat";
import { usePathname } from "@/i18n/navigation";
import { isChatHiddenPath } from "@/lib/chat";

export function ChatWidget() {
  const pathname = usePathname();
  const locale = useLocale();
  const { messages, loaded, pending, pendingStatus, error, send, retry } = useChat(locale);
  const [open, setOpen] = useState(false);
  const [unread, setUnread] = useState(0);
  const previousCount = useRef(0);
  const initialized = useRef(false);

  const hidden = isChatHiddenPath(pathname);

  useEffect(() => {
    if (!open) {
      return;
    }
    function onKeyDown(event: KeyboardEvent) {
      if (event.key === "Escape") {
        setOpen(false);
      }
    }
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [open]);

  useEffect(() => {
    if (!loaded) {
      return;
    }
    const previous = previousCount.current;
    previousCount.current = messages.length;
    if (!initialized.current) {
      // Lần đầu tải lịch sử từ DB không tính là tin chưa đọc.
      initialized.current = true;
      return;
    }
    if (!open && messages.length > previous) {
      const last = messages[messages.length - 1];
      if (last?.role === "assistant") {
        setUnread((count) => count + 1);
      }
    }
  }, [messages, open, loaded]);

  const toggleOpen = useCallback(() => {
    setOpen((current) => {
      const next = !current;
      if (next) {
        setUnread(0);
      }
      return next;
    });
  }, []);

  const minimize = useCallback(() => setOpen(false), []);

  if (hidden) {
    return null;
  }

  return (
    <>
      {open ? (
        <ChatPanel
          messages={messages}
          pending={pending}
          pendingStatus={pendingStatus}
          error={error}
          onSend={send}
          onRetry={retry}
          onMinimize={minimize}
        />
      ) : null}
      <ChatLauncher open={open} unread={unread} onToggle={toggleOpen} />
    </>
  );
}
