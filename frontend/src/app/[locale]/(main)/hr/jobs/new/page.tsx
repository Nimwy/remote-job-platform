import type { Metadata } from "next";
import { Link } from "@/i18n/navigation";
import { localeRedirect } from "@/lib/auth";

import { HrJobForm } from "@/components/HrJobForm";
import { getCategories, getTags } from "@/lib/api";
import { cookieHeader, requireUser } from "@/lib/auth";

export const metadata: Metadata = { title: "Đăng tin mới" };

export default async function NewHrJobPage() {
  const user = await requireUser("/hr/jobs/new");
  if (user.role !== "hr" || user.status !== "active") {
    await localeRedirect("/hr");
  }

  const cookie = await cookieHeader();
  const [categories, tags] = await Promise.all([getCategories(cookie), getTags(cookie)]);

  return (
    <div className="space-y-5">
      <div>
        <Link href="/hr" className="text-sm text-blue-700 hover:underline">
          ← Về khu vực HR
        </Link>
        <h1 className="mt-2 text-2xl font-semibold text-slate-900">Đăng tin mới</h1>
        <p className="mt-1 text-sm text-slate-600">
          Tin được tạo ở trạng thái nháp. Gửi duyệt khi đã sẵn sàng.
        </p>
      </div>

      <div className="rounded-xl border border-slate-200 bg-white p-6">
        <HrJobForm mode="create" categories={categories} tags={tags} />
      </div>
    </div>
  );
}
