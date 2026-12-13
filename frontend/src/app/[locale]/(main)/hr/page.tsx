import { Link } from "@/i18n/navigation";
import type { Metadata } from "next";

import { HrJobsTable } from "@/components/HrJobsTable";
import { StatsCards } from "@/components/StatsCards";
import { ApiError, getHrJobs, getHrStats } from "@/lib/api";
import { cookieHeader, requireUser } from "@/lib/auth";

export const metadata: Metadata = { title: "Khu vực HR" };

const STATUS_TABS = [
  { value: "", label: "Tất cả" },
  { value: "draft", label: "Nháp" },
  { value: "pending", label: "Chờ duyệt" },
  { value: "approved", label: "Đang hiển thị" },
  { value: "rejected", label: "Bị từ chối" },
  { value: "closed", label: "Đã đóng" },
];

export default async function HrDashboardPage({
  searchParams,
}: {
  searchParams: Promise<{ status?: string; page?: string }>;
}) {
  const user = await requireUser("/hr");
  const params = await searchParams;
  const status = params.status ?? "";
  const page = Math.max(1, Number(params.page ?? "1") || 1);

  if (user.role !== "hr") {
    return (
      <div className="rounded-xl border border-amber-200 bg-amber-50 p-6 text-sm text-amber-900">
        Tài khoản này không phải HR.{" "}
        <Link href="/" className="font-medium underline">
          Về trang chủ
        </Link>
      </div>
    );
  }

  if (user.status !== "active") {
    return (
      <div className="space-y-4">
        <h1 className="text-2xl font-semibold text-slate-900">Khu vực HR</h1>
        <div className="rounded-xl border border-amber-200 bg-amber-50 p-6 text-sm text-amber-900">
          <p className="font-medium">Tài khoản đang chờ duyệt</p>
          <p className="mt-2">
            Admin cần duyệt tài khoản HR trước khi bạn có thể đăng tin. Vui lòng quay lại sau.
          </p>
          <p className="mt-2 text-amber-800">
            Trạng thái hiện tại: <strong>{user.status}</strong>
          </p>
        </div>
      </div>
    );
  }

  const cookie = await cookieHeader();

  try {
    const [stats, jobs] = await Promise.all([
      getHrStats(cookie),
      getHrJobs(cookie, status, page),
    ]);

    return (
      <div className="space-y-6">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h1 className="text-2xl font-semibold text-slate-900">Xin chào, {user.name}</h1>
            <p className="mt-1 text-sm text-slate-600">
              {user.company_name ?? "Chưa cập nhật công ty"} · {user.email}
            </p>
          </div>
          <Link
            href="/hr/jobs/new"
            className="rounded-lg bg-blue-600 px-4 py-2 text-sm font-medium text-white hover:bg-blue-700"
          >
            + Đăng tin mới
          </Link>
        </div>

        <StatsCards stats={stats} />

        <div className="flex flex-wrap gap-2">
          {STATUS_TABS.map((tab) => {
            const href = tab.value ? `/hr?status=${tab.value}` : "/hr";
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

        <HrJobsTable jobs={jobs.items} />

        {jobs.total_pages > 1 ? (
          <nav className="flex items-center justify-between text-sm">
            <div>
              {jobs.page > 1 ? (
                <Link
                  href={`/hr?${new URLSearchParams({ ...(status ? { status } : {}), page: String(jobs.page - 1) }).toString()}`}
                  className="rounded-lg border border-slate-300 bg-white px-3 py-2"
                >
                  ← Trang trước
                </Link>
              ) : null}
            </div>
            <span className="text-slate-600">
              Trang {jobs.page} / {jobs.total_pages}
            </span>
            <div>
              {jobs.page < jobs.total_pages ? (
                <Link
                  href={`/hr?${new URLSearchParams({ ...(status ? { status } : {}), page: String(jobs.page + 1) }).toString()}`}
                  className="rounded-lg border border-slate-300 bg-white px-3 py-2"
                >
                  Trang sau →
                </Link>
              ) : null}
            </div>
          </nav>
        ) : null}
      </div>
    );
  } catch (caught) {
    const message = caught instanceof ApiError
      ? `${caught.message} (${caught.code})`
      : "Đã xảy ra lỗi không xác định";
    return (
      <div className="rounded-xl border border-red-200 bg-red-50 p-6 text-sm text-red-700">
        <p className="font-medium">Không tải được khu vực HR</p>
        <p className="mt-1">{message}</p>
      </div>
    );
  }
}
