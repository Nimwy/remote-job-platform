"use client";

import { useState } from "react";
import { useTranslations } from "next-intl";

import { Link, useRouter } from "@/i18n/navigation";

import {
  ApiError,
  approveJob,
  deleteAdminJob,
  hideJob,
  rejectJob,
  unhideJob,
} from "@/lib/api";
import { formatDate } from "@/lib/format";
import { jobPath } from "@/lib/jobUrl";
import type { AdminJob } from "@/types/api";

const STATUS_STYLES: Record<string, string> = {
  draft: "bg-slate-100 text-slate-700",
  pending: "bg-amber-50 text-amber-700",
  approved: "bg-green-50 text-green-700",
  rejected: "bg-red-50 text-red-700",
  closed: "bg-slate-100 text-slate-600",
  hidden: "bg-slate-100 text-slate-600",
  expired: "bg-slate-100 text-slate-500",
};

export function AdminJobsTable({ jobs }: { jobs: AdminJob[] }) {
  const t = useTranslations("admin.jobsTable");
  const adminT = useTranslations("admin");
  const statusT = useTranslations("status");
  const router = useRouter();
  const [busyId, setBusyId] = useState<number | null>(null);
  const [rejectingId, setRejectingId] = useState<number | null>(null);
  const [reason, setReason] = useState("");
  const [error, setError] = useState<string | null>(null);

  async function run(id: number, action: () => Promise<unknown>) {
    setBusyId(id);
    setError(null);
    try {
      await action();
      setRejectingId(null);
      setReason("");
      router.refresh();
    } catch (caught) {
      setError(caught instanceof ApiError ? caught.message : t("actionFailed"));
    } finally {
      setBusyId(null);
    }
  }

  if (jobs.length === 0) {
    return (
      <div className="rounded-xl border border-slate-200 bg-white p-8 text-center text-sm text-slate-600">
        {adminT("emptyJobs")}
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

      <div className="space-y-3">
        {jobs.map((job) => {
          const busy = busyId === job.id;
          return (
            <article key={job.id} className="rounded-xl border border-slate-200 bg-white p-4">
              <div className="flex flex-wrap items-start justify-between gap-3">
                <div>
                  <Link
                    href={jobPath(job)}
                    className="font-medium text-slate-900 hover:text-blue-700"
                  >
                    {job.title}
                  </Link>
                  <p className="mt-1 text-xs text-slate-500">
                    {job.company_name} · HR #{job.hr_id} · {job.category.name} ·{" "}
                    {formatDate(job.created_at)}
                  </p>
                  {job.rejection_reason ? (
                    <p className="mt-1 text-xs text-red-600">
                      {t("rejectionPrefix")} {job.rejection_reason}
                    </p>
                  ) : null}
                </div>
                <span
                  className={`rounded-full px-2 py-1 text-xs font-medium ${
                    STATUS_STYLES[job.status] ?? "bg-slate-100 text-slate-700"
                  }`}
                >
                  {statusT(job.status)}
                </span>
              </div>

              <div className="mt-3 flex flex-wrap items-center gap-3 text-xs">
                {job.status === "pending" ? (
                  <>
                    <button
                      type="button"
                      disabled={busy}
                      onClick={() => run(job.id, () => approveJob(job.id))}
                      className="rounded bg-green-600 px-3 py-1.5 font-medium text-white hover:bg-green-700 disabled:opacity-50"
                    >
                      {t("approve")}
                    </button>
                    <button
                      type="button"
                      disabled={busy}
                      onClick={() => {
                        setRejectingId(job.id);
                        setReason("");
                      }}
                      className="rounded border border-red-300 px-3 py-1.5 font-medium text-red-700 hover:bg-red-50 disabled:opacity-50"
                    >
                      {t("reject")}
                    </button>
                  </>
                ) : null}

                {job.status === "approved" ? (
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => run(job.id, () => hideJob(job.id))}
                    className="rounded border border-slate-300 px-3 py-1.5 font-medium text-slate-700 hover:bg-slate-50 disabled:opacity-50"
                  >
                    {t("hide")}
                  </button>
                ) : null}

                {job.status === "hidden" ? (
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => run(job.id, () => unhideJob(job.id))}
                    className="rounded border border-blue-300 px-3 py-1.5 font-medium text-blue-700 hover:bg-blue-50 disabled:opacity-50"
                  >
                    {t("unhide")}
                  </button>
                ) : null}

                <button
                  type="button"
                  disabled={busy}
                  onClick={() => {
                    if (window.confirm(t("confirmDelete", { title: job.title }))) {
                      run(job.id, () => deleteAdminJob(job.id));
                    }
                  }}
                  className="text-red-700 hover:underline disabled:opacity-50"
                >
                  {t("delete")}
                </button>
              </div>

              {rejectingId === job.id ? (
                <div className="mt-3 flex flex-wrap items-center gap-2">
                  <input
                    type="text"
                    value={reason}
                    onChange={(event) => setReason(event.target.value)}
                    placeholder={t("rejectReason")}
                    className="min-w-64 flex-1 rounded-lg border border-slate-300 px-3 py-2 text-sm"
                  />
                  <button
                    type="button"
                    disabled={busy || reason.trim() === ""}
                    onClick={() => run(job.id, () => rejectJob(job.id, reason.trim()))}
                    className="rounded bg-red-600 px-3 py-2 text-sm font-medium text-white hover:bg-red-700 disabled:opacity-50"
                  >
                    {t("confirmReject")}
                  </button>
                  <button
                    type="button"
                    onClick={() => setRejectingId(null)}
                    className="text-sm text-slate-600 hover:text-slate-900"
                  >
                    {t("cancel")}
                  </button>
                </div>
              ) : null}
            </article>
          );
        })}
      </div>
    </div>
  );
}
