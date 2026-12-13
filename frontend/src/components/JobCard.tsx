import Link from "next/link";

import { formatDate, formatSalary, jobTypeLabel } from "@/lib/format";
import { jobPath } from "@/lib/jobUrl";
import type { JobListItem } from "@/types/api";

export function JobCard({ job }: { job: JobListItem }) {
  return (
    <article className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm transition hover:border-slate-300">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h2 className="text-lg font-semibold text-slate-900">
            <Link href={jobPath(job)} className="hover:text-blue-700">
              {job.title}
            </Link>
          </h2>
          <p className="mt-1 text-sm text-slate-600">{job.company_name}</p>
        </div>
        <span className="rounded-full bg-blue-50 px-3 py-1 text-xs font-medium text-blue-700">
          {jobTypeLabel(job.job_type)}
        </span>
      </div>

      <div className="mt-3 flex flex-wrap gap-x-5 gap-y-1 text-sm text-slate-600">
        <span>{job.category.name}</span>
        {job.location ? <span>{job.location}</span> : null}
        {job.timezone ? <span>{job.timezone}</span> : null}
      </div>

      <p className="mt-3 text-sm font-medium text-slate-800">
        {formatSalary(job.salary_min, job.salary_max, job.currency)}
      </p>

      {job.tags.length > 0 ? (
        <ul className="mt-3 flex flex-wrap gap-2">
          {job.tags.map((tag) => (
            <li key={tag} className="rounded bg-slate-100 px-2 py-0.5 text-xs text-slate-600">
              {tag}
            </li>
          ))}
        </ul>
      ) : null}

      <p className="mt-4 text-xs text-slate-400">Đăng ngày {formatDate(job.created_at)}</p>
    </article>
  );
}
