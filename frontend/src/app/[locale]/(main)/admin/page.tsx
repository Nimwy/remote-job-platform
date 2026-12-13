import { Link } from "@/i18n/navigation";
import type { Metadata } from "next";

import { getAdminJobs, getAdminUsers } from "@/lib/api";
import { cookieHeader, requireAdmin } from "@/lib/auth";

export const metadata: Metadata = { title: "Quản trị" };

export default async function AdminDashboardPage() {
  await requireAdmin("/admin");
  const cookie = await cookieHeader();

  let pendingHr = 0;
  let pendingJobs = 0;
  let error: string | null = null;

  try {
    const [hrPage, jobPage] = await Promise.all([
      getAdminUsers(cookie, { status: "pending", page: 1, page_size: 1 }),
      getAdminJobs(cookie, { status: "pending", page: 1, page_size: 1 }),
    ]);
    pendingHr = hrPage.total;
    pendingJobs = jobPage.total;
  } catch (caught) {
    error = caught instanceof Error ? caught.message : "Không tải được số liệu";
  }

  const cards = [
    {
      href: "/admin/hr",
      title: "Quản lý HR",
      value: `${pendingHr} chờ duyệt`,
      description: "Duyệt, khoá, mở khoá tài khoản HR.",
    },
    {
      href: "/admin/jobs",
      title: "Kiểm duyệt tin",
      value: `${pendingJobs} chờ duyệt`,
      description: "Duyệt, từ chối, ẩn/hiện và xoá tin tuyển dụng.",
    },
    {
      href: "/admin/catalog",
      title: "Danh mục & Tag",
      value: "Quản lý catalog",
      description: "Thêm, sửa, tắt/bật category và tag.",
    },
  ];

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-semibold text-slate-900">Quản trị</h1>
        <p className="mt-1 text-sm text-slate-600">
          Khu vực Admin: duyệt HR, kiểm duyệt tin và quản lý catalog.
        </p>
      </div>

      {error ? (
        <p className="rounded-lg border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700">
          {error}
        </p>
      ) : null}

      <div className="grid gap-4 sm:grid-cols-3">
        {cards.map((card) => (
          <Link
            key={card.href}
            href={card.href}
            className="rounded-xl border border-slate-200 bg-white p-5 transition hover:border-slate-300"
          >
            <p className="text-sm text-slate-500">{card.title}</p>
            <p className="mt-2 text-xl font-semibold text-slate-900">{card.value}</p>
            <p className="mt-2 text-xs text-slate-500">{card.description}</p>
          </Link>
        ))}
      </div>
    </div>
  );
}
