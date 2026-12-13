"use client";

import { useLocale } from "next-intl";

import { usePathname, useRouter } from "@/i18n/navigation";

export function LanguageSwitcher() {
  const locale = useLocale();
  const pathname = usePathname();
  const router = useRouter();

  return (
    <label className="flex items-center gap-1 text-xs text-slate-500">
      <span className="sr-only">Language</span>
      <select
        aria-label="Language"
        value={locale}
        onChange={(event) => router.replace(pathname, { locale: event.target.value as "vi" | "en" })}
        className="rounded border border-slate-300 bg-white px-2 py-1 text-xs text-slate-700"
      >
        <option value="vi">VI</option>
        <option value="en">EN</option>
      </select>
    </label>
  );
}
