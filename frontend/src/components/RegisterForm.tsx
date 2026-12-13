"use client";

import { useState } from "react";
import { useTranslations } from "next-intl";

import { Link } from "@/i18n/navigation";
import { ApiError, registerHr } from "@/lib/api";

export function RegisterForm() {
  const t = useTranslations("auth");
  const tErrors = useTranslations("errors");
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
        setError(tErrors("registerFailed"));
      }
    } finally {
      setPending(false);
    }
  }

  if (done) {
    return (
      <div className="space-y-3 rounded-xl border border-green-200 bg-green-50 p-5 text-sm text-green-800">
        <p className="font-medium">{t("successTitle")}</p>
        <p>{t("successBody")}</p>
        <Link href="/login" className="inline-block font-medium text-green-900 underline">
          {t("goToLogin")}
        </Link>
      </div>
    );
  }

  return (
    <form onSubmit={onSubmit} className="space-y-4">
      <label className="flex flex-col gap-1 text-sm">
        <span className="text-slate-600">{t("name")}</span>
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
        <span className="text-slate-600">{t("email")}</span>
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
        <span className="text-slate-600">{t("passwordHint")}</span>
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
        <span className="text-slate-600">{t("company")}</span>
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
        {pending ? t("registering") : t("registerButton")}
      </button>
    </form>
  );
}
