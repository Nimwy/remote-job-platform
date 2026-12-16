import { getTranslations } from "next-intl/server";

import { LanguageSwitcher } from "@/components/LanguageSwitcher";
import { ChatWidget } from "@/components/chat/ChatWidget";
import { LogoutButton } from "@/components/LogoutButton";
import { SessionExpiredRedirect } from "@/components/SessionExpiredRedirect";
import { WebsiteJsonLd } from "@/components/seo/WebsiteJsonLd";
import { Link } from "@/i18n/navigation";
import { currentUser } from "@/lib/auth";
import { SITE_NAME } from "@/lib/site";

export default async function MainLayout({ children }: { children: React.ReactNode }) {
  const [user, t, footer] = await Promise.all([
    currentUser(),
    getTranslations("nav"),
    getTranslations("footer"),
  ]);

  return (
    <div className="flex min-h-screen flex-col">
      <WebsiteJsonLd />
      <SessionExpiredRedirect />
      <header className="border-b border-slate-200 bg-white">
        <div className="mx-auto flex max-w-5xl items-center justify-between gap-3 px-4 py-4">
          <Link href="/" className="text-lg font-semibold text-slate-900">
            {SITE_NAME}
          </Link>
          <nav className="flex flex-wrap items-center justify-end gap-3 text-sm text-slate-600">
            <Link href="/" className="hover:text-slate-900">
              {t("jobs")}
            </Link>
            {user ? (
              <>
                {user.role === "hr" ? (
                  <>
                    <Link href="/hr" className="hover:text-slate-900">
                      {t("hr")}
                    </Link>
                    <Link href="/hr/profile" className="hover:text-slate-900">
                      {t("profile")}
                    </Link>
                  </>
                ) : null}
                {user.role === "admin" ? (
                  <Link href="/admin" className="hover:text-slate-900">
                    {t("admin")}
                  </Link>
                ) : null}
                <span className="hidden text-slate-400 sm:inline">{user.email}</span>
                <LogoutButton />
              </>
            ) : (
              <>
                <Link href="/login" className="hover:text-slate-900">
                  {t("login")}
                </Link>
                <Link
                  href="/register"
                  className="rounded-lg bg-slate-900 px-3 py-1.5 font-medium text-white hover:bg-slate-800"
                >
                  {t("register")}
                </Link>
              </>
            )}
            <LanguageSwitcher />
          </nav>
        </div>
      </header>
      <main className="mx-auto w-full max-w-5xl flex-1 px-4 py-8">{children}</main>
      <footer className="border-t border-slate-200 bg-white py-6">
        <div className="mx-auto max-w-5xl px-4 text-sm text-slate-500">
          {footer("tagline")}
        </div>
      </footer>
      <ChatWidget />
    </div>
  );
}
