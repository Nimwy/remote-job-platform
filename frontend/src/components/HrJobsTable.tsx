"use client";

import { Link, useRouter } from "@/i18n/navigation";
import { useState } from "react";

import { ApiError, closeHrJob, deleteHrJob, submitHrJob } from "@/lib/api";
import { jobPath } from "@/lib/jobUrl";
import type { HrJob } from "@/types/api";

const STATUS_STYLES: Record<string, string> = {
  draft: "bg-slate-100 text-slate-700",
  pending: "bg-amber-50 text-amber-700",
  approved: "bg-green-50 text-green-700",
  rejected: "bg-red-50 text-red-700",
  closed: "bg-slate-100 text-slate-600",
  hidden: "bg-slate-100 text-slate-600",
  expired: "bg-slate-100 text-slate-500",
};

const STATUS_LABELS: Record<string, string> = {
  draft: "Nháp",
  pending: "Chờ duyệt",
  approved: "Đang hiển thị",
  rejected: "Bị từ chối",
  closed: "Đã đóng",
  hidden: "Bị ẩn",
  expired: "Hết hạn",
};

export function HrJobsTable({ jobs }: { jobs: HrJob[] }) {
  const router = useRouter();
  const [busyId, setBusyId] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);

  async function run(id: number, action: () => Promise<unknown>) {
    setBusyId(id);
    setError(null);
    try {
      await action();
      router.refresh();
    } catch (caught) {
      setError(caught instanceof ApiError ? caught.message : "Thao tác thất bại");
    } finally {
      setBusyId(null);
    }
  }

  if (jobs.length === 0) {
    return (
      <div className="rounded-xl border border-slate-200 bg-white p-8 text-center text-sm text-slate-600">
        Chưa có tin tuyển dụng nào.{" "}
        <Link href="/hr/jobs/new" className="font-medium text-blue-700 hover:underline">
          Đăng tin đầu tiên
        </Link>
      </div>
    );
  }

  return (
    <div className="space-y-3">
      {error ? (
        <p className="rounded-lg border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700">
          {error}
        </p>
      ) : null}

      <div className="overflow-hidden rounded-xl border border-slate-200 bg-white">
        <table className="w-full text-left text-sm">
          <thead className="bg-slate-50 text-xs uppercase text-slate-500">
            <tr>
              <th className="px-4 py-3">Tin</th>
              <th className="px-4 py-3">Trạng thái</th>
              <th className="px-4 py-3">Lượt xem</th>
              <th className="px-4 py-3 text-right">Thao tác</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-100">
            {jobs.map((job) => {
              const busy = busyId === job.id;
              return (
                <tr key={job.id} className="align-top">
                  <td className="px-4 py-3">
                    <Link href={jobPath(job)} className="font-medium text-slate-900 hover:text-blue-700">
                      {job.title}
                    </Link>
                    <p className="mt-1 text-xs text-slate-500">
                      {job.category.name} · {job.location ?? "Không có địa điểm"}
                    </p>
                    {job.rejection_reason ? (
                      <p className="mt-1 text-xs text-red-600">
                        Lý do: {job.rejection_reason}
                      </p>
                    ) : null}
                  </td>
                  <td className="px-4 py-3">
                    <span className={`rounded-full px-2 py-1 text-xs font-medium ${STATUS_STYLES[job.status] ?? "bg-slate-100 text-slate-700"}`}>
                      {STATUS_LABELS[job.status] ?? job.status}
                    </span>
                  </td>
                  <td className="px-4 py-3 text-slate-600">{job.views}</td>
                  <td className="px-4 py-3">
                    <div className="flex flex-wrap justify-end gap-3 text-xs">
                      <Link href={`/hr/jobs/${job.id}/edit`} className="text-blue-700 hover:underline">
                        Sửa
                      </Link>

                      {(job.status === "draft" || job.status === "rejected") ? (
                        <button
                          type="button"
                          disabled={busy}
                          onClick={() => run(job.id, () => submitHrJob(job.id))}
                          className="text-amber-700 hover:underline disabled:opacity-50"
                        >
                          Gửi duyệt
                        </button>
                      ) : null}

                      {job.status === "approved" ? (
                        <button
                          type="button"
                          disabled={busy}
                          onClick={() => run(job.id, () => closeHrJob(job.id))}
                          className="text-slate-700 hover:underline disabled:opacity-50"
                        >
                          Đóng tin
                        </button>
                      ) : null}

                      {["draft", "rejected", "closed", "expired"].includes(job.status) ? (
                        <button
                          type="button"
                          disabled={busy}
                          onClick={() => {
                            if (window.confirm("Xoá tin này?")) {
                              run(job.id, () => deleteHrJob(job.id));
                            }
                          }}
                          className="text-red-700 hover:underline disabled:opacity-50"
                        >
                          Xoá
                        </button>
                      ) : null}
                    </div>
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
    </div>
  );
}
