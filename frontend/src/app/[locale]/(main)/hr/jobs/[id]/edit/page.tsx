import type { Metadata } from "next";
import { Link } from "@/i18n/navigation";
import { localeRedirect } from "@/lib/auth";

import { HrJobForm } from "@/components/HrJobForm";
import { getCategories, getHrJob, getTags } from "@/lib/api";
import { cookieHeader, requireUser } from "@/lib/auth";

export const metadata: Metadata = { title: "Sửa tin tuyển dụng" };

export default async function EditHrJobPage({
  params,
}: {
  params: Promise<{ id: string }>;
}) {
  const { id } = await params;
  const user = await requireUser(`/hr/jobs/${id}/edit`);
  if (user.role !== "hr" || user.status !== "active") {
    await localeRedirect("/hr");
  }

  const cookie = await cookieHeader();

  try {
    const [job, categories, tags] = await Promise.all([
      getHrJob(cookie, id),
      getCategories(cookie),
      getTags(cookie),
    ]);

    return (
      <div className="space-y-5">
        <div>
          <Link href="/hr" className="text-sm text-blue-700 hover:underline">
            ← Về khu vực HR
          </Link>
          <h1 className="mt-2 text-2xl font-semibold text-slate-900">Sửa tin: {job.title}</h1>
          <p className="mt-1 text-sm text-slate-600">Trạng thái hiện tại: {job.status}</p>
        </div>

        <div className="rounded-xl border border-slate-200 bg-white p-6">
          <HrJobForm mode="edit" job={job} categories={categories} tags={tags} />
        </div>
      </div>
    );
  } catch {
    return (
      <div className="space-y-4">
        <Link href="/hr" className="text-sm text-blue-700 hover:underline">
          ← Về khu vực HR
        </Link>
        <div className="rounded-xl border border-slate-200 bg-white p-8 text-center">
          <p className="font-medium text-slate-900">Không tìm thấy tin tuyển dụng</p>
          <p className="mt-1 text-sm text-slate-600">Tin không tồn tại hoặc không thuộc tài khoản của bạn.</p>
        </div>
      </div>
    );
  }
}
