import { Link } from "@/i18n/navigation";
import type { Metadata } from "next";

export const metadata: Metadata = { title: "Không có quyền truy cập" };

export default function AdminNotAllowedPage() {
  return (
    <div className="mx-auto max-w-lg rounded-xl border border-amber-200 bg-amber-50 p-6 text-sm text-amber-900">
      <p className="font-medium">Khu vực này dành cho Admin</p>
      <p className="mt-2">Tài khoản đang đăng nhập không có quyền quản trị.</p>
      <Link href="/" className="mt-3 inline-block font-medium underline">
        Về trang chủ
      </Link>
    </div>
  );
}
