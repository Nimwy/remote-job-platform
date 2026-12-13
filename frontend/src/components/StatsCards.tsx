import type { HrStats } from "@/types/api";

const ITEMS: { key: keyof HrStats; label: string; accent: string }[] = [
  { key: "total", label: "Tổng tin", accent: "text-slate-900" },
  { key: "approved", label: "Đang hiển thị", accent: "text-green-700" },
  { key: "pending", label: "Chờ duyệt", accent: "text-amber-700" },
  { key: "draft", label: "Nháp", accent: "text-slate-600" },
  { key: "rejected", label: "Bị từ chối", accent: "text-red-700" },
  { key: "closed", label: "Đã đóng", accent: "text-slate-600" },
  { key: "hidden", label: "Bị ẩn", accent: "text-slate-600" },
  { key: "expired", label: "Hết hạn", accent: "text-slate-600" },
];

export function StatsCards({ stats }: { stats: HrStats }) {
  return (
    <dl className="grid grid-cols-2 gap-3 sm:grid-cols-4">
      {ITEMS.map((item) => (
        <div key={item.key} className="rounded-xl border border-slate-200 bg-white p-4">
          <dt className="text-xs text-slate-500">{item.label}</dt>
          <dd className={`mt-1 text-2xl font-semibold ${item.accent}`}>{stats[item.key]}</dd>
        </div>
      ))}
    </dl>
  );
}
