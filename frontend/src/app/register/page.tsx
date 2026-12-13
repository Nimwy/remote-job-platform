import type { Metadata } from "next";
import { redirect } from "next/navigation";

import { RegisterForm } from "@/components/RegisterForm";
import { currentUser } from "@/lib/auth";

export const metadata: Metadata = { title: "Đăng ký HR" };

export default async function RegisterPage() {
  const user = await currentUser();
  if (user) {
    redirect(user.role === "hr" ? "/hr" : "/");
  }

  return (
    <div className="mx-auto max-w-md space-y-5">
      <div>
        <h1 className="text-2xl font-semibold text-slate-900">Đăng ký tài khoản HR</h1>
        <p className="mt-1 text-sm text-slate-600">
          Tài khoản mới cần Admin duyệt trước khi đăng tin.
        </p>
      </div>

      <div className="rounded-xl border border-slate-200 bg-white p-6">
        <RegisterForm />
      </div>

      <p className="text-center text-sm text-slate-600">
        Đã có tài khoản?{" "}
        <a href="/login" className="font-medium text-blue-700 hover:underline">
          Đăng nhập
        </a>
      </p>
    </div>
  );
}
