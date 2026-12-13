import Link from "next/link";
import type { Metadata } from "next";
import { notFound } from "next/navigation";

import { JobPostingJsonLd } from "@/components/seo/JobPostingJsonLd";
import { JobBreadcrumbJsonLd } from "@/components/seo/JobListJsonLd";
import { contactHref, contactLabel, formatDate, formatSalary, jobTypeLabel } from "@/lib/format";
import { ApiError, getJob } from "@/lib/api";
import { jobCanonicalPath, parseJobId } from "@/lib/jobUrl";
import { absoluteUrl } from "@/lib/site";
import type { JobDetail } from "@/types/api";

type Params = Promise<{ slugId: string }>;

export async function generateMetadata({ params }: { params: Params }): Promise<Metadata> {
  const { slugId } = await params;
  const id = parseJobId(slugId);
  if (id === null) {
    return { title: "Không tìm thấy việc làm" };
  }

  try {
    const job = await getJob(id);
    const canonical = jobCanonicalPath(job);
    const description = job.description.replace(/\s+/g, " ").slice(0, 160);

    return {
      title: `${job.title} — ${job.company_name}`,
      description,
      alternates: { canonical },
      openGraph: {
        type: "website",
        url: absoluteUrl(canonical),
        title: `${job.title} — ${job.company_name}`,
        description,
        siteName: "Remote Job Platform",
      },
      twitter: {
        card: "summary",
        title: `${job.title} — ${job.company_name}`,
        description,
      },
    };
  } catch {
    return { title: "Không tìm thấy việc làm" };
  }
}

export default async function JobDetailPage({ params }: { params: Params }) {
  const { slugId } = await params;
  const id = parseJobId(slugId);
  if (id === null) {
    notFound();
  }

  let job: JobDetail | null = null;
  let error: { code: string; message: string } | null = null;

  try {
    job = await getJob(id);
  } catch (caught) {
    if (caught instanceof ApiError) {
      error = { code: caught.code, message: caught.message };
    } else {
      error = { code: "unknown", message: "Đã xảy ra lỗi không xác định" };
    }
  }

  if (error || !job) {
    return (
      <div className="space-y-4">
        <Link href="/" className="text-sm text-blue-700 hover:underline">
          ← Về danh sách việc làm
        </Link>
        <div className="rounded-xl border border-slate-200 bg-white p-8 text-center">
          <p className="text-lg font-medium text-slate-900">Không tìm thấy việc làm</p>
          <p className="mt-2 text-sm text-slate-600">
            {error?.message ?? "Tin tuyển dụng không tồn tại hoặc không còn công khai."}
          </p>
        </div>
      </div>
    );
  }

  const canonical = jobCanonicalPath(job);
  const isLegacyUrl = slugId !== `${job.slug}-${job.id}`;

  return (
    <article className="space-y-6">
      {isLegacyUrl ? (
        <p className="rounded-lg border border-amber-200 bg-amber-50 px-3 py-2 text-xs text-amber-800">
          URL cũ dạng <code>/jobs/&lt;id&gt;</code> vẫn dùng được; URL chuẩn là{" "}
          <Link href={canonical} className="font-medium underline">
            {canonical}
          </Link>
          .
        </p>
      ) : null}

      <Link href="/" className="text-sm text-blue-700 hover:underline">
        ← Về danh sách việc làm
      </Link>

      <header className="rounded-xl border border-slate-200 bg-white p-6">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h1 className="text-2xl font-semibold text-slate-900">{job.title}</h1>
            <p className="mt-1 text-slate-600">{job.company_name}</p>
          </div>
          <span className="rounded-full bg-blue-50 px-3 py-1 text-sm font-medium text-blue-700">
            {jobTypeLabel(job.job_type)}
          </span>
        </div>

        <dl className="mt-5 grid gap-3 text-sm sm:grid-cols-2">
          <div>
            <dt className="text-slate-500">Danh mục</dt>
            <dd className="font-medium text-slate-800">{job.category.name}</dd>
          </div>
          <div>
            <dt className="text-slate-500">Lương</dt>
            <dd className="font-medium text-slate-800">
              {formatSalary(job.salary_min, job.salary_max, job.currency)}
            </dd>
          </div>
          <div>
            <dt className="text-slate-500">Địa điểm</dt>
            <dd className="font-medium text-slate-800">{job.location ?? "Không xác định"}</dd>
          </div>
          <div>
            <dt className="text-slate-500">Múi giờ</dt>
            <dd className="font-medium text-slate-800">{job.timezone ?? "Không xác định"}</dd>
          </div>
          <div>
            <dt className="text-slate-500">Ngày đăng</dt>
            <dd className="font-medium text-slate-800">{formatDate(job.created_at)}</dd>
          </div>
          <div>
            <dt className="text-slate-500">Hạn nộp</dt>
            <dd className="font-medium text-slate-800">
              {job.expires_at ? formatDate(job.expires_at) : "Không có"}
            </dd>
          </div>
        </dl>

        {job.tags.length > 0 ? (
          <ul className="mt-4 flex flex-wrap gap-2">
            {job.tags.map((tag) => (
              <li key={tag} className="rounded bg-slate-100 px-2 py-1 text-xs text-slate-700">
                {tag}
              </li>
            ))}
          </ul>
        ) : null}
      </header>

      <section className="rounded-xl border border-slate-200 bg-white p-6">
        <h2 className="text-lg font-semibold text-slate-900">Mô tả công việc</h2>
        <p className="mt-3 whitespace-pre-line text-slate-700">{job.description}</p>

        <h2 className="mt-6 text-lg font-semibold text-slate-900">Yêu cầu</h2>
        <p className="mt-3 whitespace-pre-line text-slate-700">{job.requirements}</p>
      </section>

      <section className="rounded-xl border border-slate-200 bg-white p-6">
        <h2 className="text-lg font-semibold text-slate-900">Liên hệ</h2>
        {job.contacts.length === 0 ? (
          <p className="mt-2 text-sm text-slate-600">
            HR chưa công khai kênh liên hệ. Vui lòng quay lại sau.
          </p>
        ) : (
          <ul className="mt-3 space-y-2 text-sm">
            {job.contacts.map((contact) => {
              const href = contactHref(contact.channel, contact.value);
              return (
                <li key={`${contact.channel}-${contact.value}`}>
                  <span className="text-slate-500">{contactLabel(contact.channel)}: </span>
                  {href ? (
                    <a href={href} className="font-medium text-blue-700 hover:underline">
                      {contact.value}
                    </a>
                  ) : (
                    <span className="font-medium text-slate-800">{contact.value}</span>
                  )}
                </li>
              );
            })}
          </ul>
        )}
        <p className="mt-4 text-xs text-slate-400">
          {job.views} lượt xem · Nền tảng không nhận CV, vui lòng liên hệ trực tiếp HR.
        </p>
      </section>

      <JobPostingJsonLd job={job} />
      <JobBreadcrumbJsonLd job={job} />
    </article>
  );
}
