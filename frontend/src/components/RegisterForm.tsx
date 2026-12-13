"use client";

import { useState } from "react";

import { ApiError, registerHr } from "@/lib/api";

export function RegisterForm() {
  const [form, setForm] = useState({
    name: "",
    email: "",
    password: "",
    company_name: "",
  });
  const [error, setError] = useState<string | null>(null);
  const [done, setDone] = useState(false);
  const [pending, setPending] = useState(false);

  function update(key: keyof typeof form, value: string) {
    setForm((current) => ({ ...current, [key]: value }));
  }

  async function onSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setPending(true);
    setError(null);
    try {
      await registerHr(form);
      setDone(true);
    } catch (caught) {
      if (caught instanceof ApiError) {
        setError(
          caught.details.length > 0
            ? `${caught.message} (${caught.details.map((d) => d.field).join(", ")})`
            : caught.message,
        );
      } else {
        setError("Đăng ký thất bại");
      }
    } finally {
      setPending(false);
    }
  }

  if (done) {
    return (
      <div className="space-y-3 rounded-xl border border-green-200 bg-green-50 p-5 text-sm text-green-800">
        <p className="font-medium">Đăng ký thành công</p>
        <p>
          Tài khoản HR đang chờ Admin duyệt. Bạn có thể đăng nhập ngay, nhưng chỉ dùng được
          chức năng đăng tin sau khi được duyệt.
        </p>
        <a href="/login" className="inline-block font-medium text-green-900 underline">
          Đi tới đăng nhập
        </a>
      </div>
    );
  }

  return (
    <form onSubmit={onSubmit} className="space-y-4">
      <label className="flex flex-col gap-1 text-sm">
        <span className="text-slate-600">Họ tên</span>
        <input
          id="name"
          name="name"
          required
          maxLength={100}
          value={form.name}
          onChange={(event) => update("name", event.target.value)}
          className="rounded-lg border border-slate-300 px-3 py-2"
        />
      </label>

      <label className="flex flex-col gap-1 text-sm">
        <span className="text-slate-600">Email</span>
        <input
          id="email"
          name="email"
          type="email"
          required
          value={form.email}
          onChange={(event) => update("email", event.target.value)}
          className="rounded-lg border border-slate-300 px-3 py-2"
        />
      </label>

      <label className="flex flex-col gap-1 text-sm">
        <span className="text-slate-600">Mật khẩu (tối thiểu 8 ký tự)</span>
        <input
          id="password"
          name="password"
          type="password"
          required
          minLength={8}
          maxLength={100}
          value={form.password}
          onChange={(event) => update("password", event.target.value)}
          className="rounded-lg border border-slate-300 px-3 py-2"
        />
      </label>

      <label className="flex flex-col gap-1 text-sm">
        <span className="text-slate-600">Công ty</span>
        <input
          id="company_name"
          name="company_name"
          required
          maxLength={150}
          value={form.company_name}
          onChange={(event) => update("company_name", event.target.value)}
          className="rounded-lg border border-slate-300 px-3 py-2"
        />
      </label>

      {error ? (
        <p className="rounded-lg border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700">
          {error}
        </p>
      ) : null}

      <button
        type="submit"
        disabled={pending}
        className="w-full rounded-lg bg-blue-600 px-4 py-2 font-medium text-white hover:bg-blue-700 disabled:opacity-60"
      >
        {pending ? "Đang gửi..." : "Đăng ký tài khoản HR"}
      </button>
    </form>
  );
}
