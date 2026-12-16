"use client";

import { useTranslations } from "next-intl";

export function ChatLauncher({
  open,
  unread,
  onToggle,
}: {
  open: boolean;
  unread: number;
  onToggle: () => void;
}) {
  const t = useTranslations("chat");
  const label = open
    ? t("close")
    : unread > 0
      ? `${t("open")} (${t("unread", { count: unread })})`
      : t("open");

  return (
    <button
      type="button"
      onClick={onToggle}
      aria-label={label}
      aria-expanded={open}
      className="fixed bottom-5 right-5 z-50 flex h-14 w-14 items-center justify-center rounded-full bg-primary text-on-primary shadow-modal transition-colors hover:bg-primary-container focus:outline-none focus:ring-2 focus:ring-primary-fixed-dim focus:ring-offset-2"
    >
      {open ? (
        <svg aria-hidden="true" viewBox="0 0 24 24" className="h-6 w-6" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round">
          <path d="M6 6l12 12M18 6L6 18" />
        </svg>
      ) : (
        <svg aria-hidden="true" viewBox="0 0 28 28" className="h-7 w-7" fill="currentColor">
          <path d="M14 3C7.925 3 3 7.253 3 12.5c0 2.42 1.03 4.63 2.72 6.31-.18 1.32-.73 2.57-1.62 3.5a.5.5 0 0 0 .42.84c2.06-.14 3.88-.84 5.25-1.84 1.35.45 2.8.69 4.23.69 6.075 0 11-4.253 11-9.5S20.075 3 14 3Zm-4.5 10.75a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3Zm4.5 0a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3Zm4.5 0a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3Z" />
        </svg>
      )}
      {!open ? (
        <span
          aria-hidden="true"
          className="absolute -right-0.5 -top-0.5 h-3.5 w-3.5 rounded-full border-2 border-surface-container-lowest bg-emerald-500"
        />
      ) : null}
      {unread > 0 && !open ? (
        <span
          aria-hidden="true"
          className="absolute -left-1 -top-1 flex h-5 min-w-5 items-center justify-center rounded-full bg-error px-1 text-[11px] font-semibold text-on-error"
        >
          {unread > 9 ? "9+" : unread}
        </span>
      ) : null}
    </button>
  );
}
