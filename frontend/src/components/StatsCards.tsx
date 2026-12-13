import { getTranslations } from "next-intl/server";

import type { HrStats } from "@/types/api";

const ITEMS: { key: keyof HrStats; label: string; accent: string }[] = [
  { key: "total", label: "total", accent: "text-slate-900" },
  { key: "open", label: "open", accent: "text-green-700" },
  { key: "pending", label: "pending", accent: "text-amber-700" },
  { key: "draft", label: "draft", accent: "text-slate-600" },
  { key: "rejected", label: "rejected", accent: "text-red-700" },
  { key: "closed", label: "closed", accent: "text-slate-600" },
  { key: "hidden", label: "hidden", accent: "text-slate-600" },
  { key: "expired", label: "expired", accent: "text-slate-600" },
];

export async function StatsCards({ stats }: { stats: HrStats }) {
  const t = await getTranslations("hr.stats");

  return (
    <dl className="grid grid-cols-2 gap-3 sm:grid-cols-4">
      {ITEMS.map((item) => (
        <div key={item.key} className="rounded-xl border border-slate-200 bg-white p-4">
          <dt className="text-xs text-slate-500">{t(item.label)}</dt>
          <dd className={`mt-1 text-2xl font-semibold ${item.accent}`}>{stats[item.key]}</dd>
        </div>
      ))}
    </dl>
  );
}
