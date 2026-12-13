"use client";

import { useState } from "react";
import { useRouter } from "@/i18n/navigation";

import {
  ApiError,
  approveHrUser,
  blockHrUser,
  unblockHrUser,
} from "@/lib/api";
import type { AdminUser } from "@/types/api";

const STATUS_STYLES: Record<string, string> = {
  pending: "bg-amber-50 text-amber-700",
  active: "bg-green-50 text-green-700",
  blocking: "bg-orange-50 text-orange-700",
  blocked: "bg-red-50 text-red-700",
  unblocking: "bg-orange-50 text-orange-700",
};

const STATUS_LABELS: Record<string, string> = {
  pending: "Chờ duyệt",
  active: "Hoạt động",
  blocking: "Đang khoá",
  blocked: "Bị khoá",
  unblocking: "Đang mở",
};

export function AdminHrTable({ users }: { users: AdminUser[] }) {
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

  if (users.length === 0) {
    return (
      <div className="rounded-xl border border-slate-200 bg-white p-8 text-center text-sm text-slate-600">
        Không có tài khoản HR nào khớp bộ lọc.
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
              <th className="px-4 py-3">HR</th>
              <th className="px-4 py-3 text-right">Số tin</th>
              <th className="px-4 py-3">Trạng thái</th>
              <th className="px-4 py-3 text-right">Thao tác</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-100">
            {users.map((user) => {
              const busy = busyId === user.id;
              return (
                <tr key={user.id} className="align-top">
                  <td className="px-4 py-3">
                    <p className="font-medium text-slate-900">{user.name}</p>
                    <p className="text-xs text-slate-500">{user.email}</p>
                    <p className="text-xs text-slate-500">
                      {user.company_name ?? "Chưa có công ty"}
                    </p>
                  </td>
                  <td className="px-4 py-3 text-right font-medium text-slate-800">
                    {user.job_count ?? "—"}
                  </td>
                  <td className="px-4 py-3">
                    <span
                      className={`rounded-full px-2 py-1 text-xs font-medium ${
                        STATUS_STYLES[user.status] ?? "bg-slate-100 text-slate-700"
                      }`}
                    >
                      {STATUS_LABELS[user.status] ?? user.status}
                    </span>
                    {user.projection_sync ? (
                      <p className="mt-1 text-xs text-slate-400">projection: {user.projection_sync}</p>
                    ) : null}
                  </td>
                  <td className="px-4 py-3">
                    <div className="flex flex-wrap justify-end gap-3 text-xs">
                      {user.status === "pending" ? (
                        <button
                          type="button"
                          disabled={busy}
                          onClick={() => run(user.id, () => approveHrUser(user.id))}
                          className="text-green-700 hover:underline disabled:opacity-50"
                        >
                          Duyệt
                        </button>
                      ) : null}

                      {user.status === "active" ? (
                        <button
                          type="button"
                          disabled={busy}
                          onClick={() => {
                            if (window.confirm(`Khoá HR ${user.email}?`)) {
                              run(user.id, () => blockHrUser(user.id));
                            }
                          }}
                          className="text-red-700 hover:underline disabled:opacity-50"
                        >
                          Khoá
                        </button>
                      ) : null}

                      {user.status === "blocked" ? (
                        <button
                          type="button"
                          disabled={busy}
                          onClick={() => run(user.id, () => unblockHrUser(user.id))}
                          className="text-blue-700 hover:underline disabled:opacity-50"
                        >
                          Mở khoá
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
