import { Link } from "@/i18n/navigation";
import type { Metadata } from "next";

import { AdminHrTable } from "@/components/admin/AdminHrTable";
import { ApiError, getAdminUsers } from "@/lib/api";
import { cookieHeader, requireAdmin } from "@/lib/auth";

export const metadata: Metadata = { title: "Quản lý HR" };

const STATUS_TABS = [
  { value: "", label: "Tất cả" },
  { value: "pending", label: "Chờ duyệt" },
  { value: "active", label: "Hoạt động" },
  { value: "blocked", label: "Bị khoá" },
];

export default async function AdminHrPage({
  searchParams,
}: {
  searchParams: Promise<{ status?: string; search?: string; page?: string }>;
}) {
  await requireAdmin("/admin/hr");
  const params = await searchParams;
  const status = params.status ?? "";
  const search = params.search ?? "";
  const page = Math.max(1, Number(params.page ?? "1") || 1);
  const cookie = await cookieHeader();

  try {
    const users = await getAdminUsers(cookie, {
      status,
      search,
      page,
      page_size: 20,
    });

    const pageHref = (nextPage: number) =>
      `/admin/hr?${new URLSearchParams({
        ...(status ? { status } : {}),
        ...(search ? { search } : {}),
        page: String(nextPage),
      }).toString()}`;

    return (
      <div className="space-y-5">
        <div>
          <Link href="/admin" className="text-sm text-blue-700 hover:underline">
            ← Quản trị
          </Link>
          <h1 className="mt-2 text-2xl font-semibold text-slate-900">Quản lý HR</h1>
          <p className="mt-1 text-sm text-slate-600">
            Tài khoản mới cần được duyệt trước khi đăng tin.
          </p>
        </div>

        <form method="get" action="/admin/hr" className="flex flex-wrap items-end gap-2">
          {status ? <input type="hidden" name="status" value={status} /> : null}
          <label className="flex flex-col gap-1 text-sm">
            <span className="text-slate-500">Tìm theo tên/email</span>
            <input
              type="search"
              name="search"
              defaultValue={search}
              className="rounded-lg border border-slate-300 px-3 py-2"
            />
          </label>
          <button
            type="submit"
            className="rounded-lg bg-slate-900 px-4 py-2 text-sm font-medium text-white hover:bg-slate-800"
          >
            Tìm
          </button>
        </form>

        <div className="flex flex-wrap gap-2">
          {STATUS_TABS.map((tab) => {
            const href = `/admin/hr?${new URLSearchParams({
              ...(tab.value ? { status: tab.value } : {}),
              ...(search ? { search } : {}),
            }).toString()}`;
            const active = status === tab.value;
            return (
              <Link
                key={tab.value || "all"}
                href={href}
                className={`rounded-full px-3 py-1 text-sm ${
                  active
                    ? "bg-slate-900 text-white"
                    : "border border-slate-300 bg-white text-slate-700 hover:border-slate-400"
                }`}
              >
                {tab.label}
              </Link>
            );
          })}
        </div>

        <AdminHrTable users={users.items} />

        {users.total_pages > 1 ? (
          <nav className="flex items-center justify-between text-sm">
            <div>
              {users.page > 1 ? (
                <Link href={pageHref(users.page - 1)} className="rounded-lg border border-slate-300 bg-white px-3 py-2">
                  ← Trang trước
                </Link>
              ) : null}
            </div>
            <span className="text-slate-600">
              Trang {users.page} / {users.total_pages}
            </span>
            <div>
              {users.page < users.total_pages ? (
                <Link href={pageHref(users.page + 1)} className="rounded-lg border border-slate-300 bg-white px-3 py-2">
                  Trang sau →
                </Link>
              ) : null}
            </div>
          </nav>
        ) : null}
      </div>
    );
  } catch (caught) {
    const message = caught instanceof ApiError ? `${caught.message} (${caught.code})` : "Lỗi không xác định";
    return (
      <div className="rounded-xl border border-red-200 bg-red-50 p-6 text-sm text-red-700">
        <p className="font-medium">Không tải được danh sách HR</p>
        <p className="mt-1">{message}</p>
      </div>
    );
  }
}
