import type { Metadata } from "next";

import { LoginForm } from "@/components/LoginForm";
import { currentUser } from "@/lib/auth";
import { redirect } from "next/navigation";

export const metadata: Metadata = { title: "Đăng nhập" };

export default async function LoginPage({
  searchParams,
}: {
  searchParams: Promise<{ next?: string }>;
}) {
  const { next } = await searchParams;
  const user = await currentUser();
  if (user) {
    redirect(user.role === "hr" ? "/hr" : "/");
  }

  return (
    <div className="mx-auto max-w-md space-y-5">
      <div>
        <h1 className="text-2xl font-semibold text-slate-900">Đăng nhập</h1>
        <p className="mt-1 text-sm text-slate-600">
          Dành cho HR và Admin. Người tìm việc không cần tài khoản.
        </p>
      </div>

      <div className="rounded-xl border border-slate-200 bg-white p-6">
        <LoginForm next={next} />
      </div>

      <p className="text-center text-sm text-slate-600">
        Chưa có tài khoản HR?{" "}
        <a href="/register" className="font-medium text-blue-700 hover:underline">
          Đăng ký
        </a>
      </p>
    </div>
  );
}
