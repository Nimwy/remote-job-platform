import { Link } from "@/i18n/navigation";
import type { Metadata } from "next";

import { CatalogManager } from "@/components/admin/CatalogManager";
import { ApiError, getAdminCategories, getAdminTags } from "@/lib/api";
import { cookieHeader, requireAdmin } from "@/lib/auth";

export const metadata: Metadata = { title: "Danh mục & Tag" };

export default async function AdminCatalogPage() {
  await requireAdmin("/admin/catalog");
  const cookie = await cookieHeader();

  try {
    const [categories, tags] = await Promise.all([
      getAdminCategories(cookie),
      getAdminTags(cookie),
    ]);

    return (
      <div className="space-y-5">
        <div>
          <Link href="/admin" className="text-sm text-blue-700 hover:underline">
            ← Quản trị
          </Link>
          <h1 className="mt-2 text-2xl font-semibold text-slate-900">Danh mục & Tag</h1>
          <p className="mt-1 text-sm text-slate-600">
            Danh mục/tag đang tắt sẽ không xuất hiện trong bộ lọc public.
          </p>
        </div>

        <CatalogManager categories={categories} tags={tags} />
      </div>
    );
  } catch (caught) {
    const message = caught instanceof ApiError ? `${caught.message} (${caught.code})` : "Lỗi không xác định";
    return (
      <div className="rounded-xl border border-red-200 bg-red-50 p-6 text-sm text-red-700">
        <p className="font-medium">Không tải được catalog</p>
        <p className="mt-1">{message}</p>
      </div>
    );
  }
}
