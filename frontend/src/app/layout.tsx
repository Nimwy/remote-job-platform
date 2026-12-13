import type { Metadata } from "next";

import { LogoutButton } from "@/components/LogoutButton";
import { WebsiteJsonLd } from "@/components/seo/WebsiteJsonLd";
import { currentUser } from "@/lib/auth";
import { SITE_DESCRIPTION, SITE_NAME, SITE_URL } from "@/lib/site";

import "./globals.css";

const siteName = SITE_NAME;

export const metadata: Metadata = {
  metadataBase: new URL(SITE_URL),
  title: {
    default: `${siteName} — Việc làm IT remote`,
    template: `%s | ${siteName}`,
  },
  description: SITE_DESCRIPTION,
  alternates: { canonical: "/" },
  openGraph: {
    type: "website",
    siteName,
    url: SITE_URL,
    title: `${siteName} — Việc làm IT remote`,
    description: SITE_DESCRIPTION,
  },
  robots: { index: true, follow: true },
};

export default async function RootLayout({ children }: { children: React.ReactNode }) {
  const user = await currentUser();

  return (
    <html lang="vi">
      <body className="min-h-screen antialiased">
        <WebsiteJsonLd />
        <header className="border-b border-slate-200 bg-white">
          <div className="mx-auto flex max-w-5xl items-center justify-between px-4 py-4">
            <a href="/" className="text-lg font-semibold text-slate-900">
              {siteName}
            </a>
            <nav className="flex items-center gap-4 text-sm text-slate-600">
              <a href="/" className="hover:text-slate-900">
                Việc làm
              </a>
              {user ? (
                <>
                  {user.role === "hr" ? (
                    <a href="/hr" className="hover:text-slate-900">
                      Khu vực HR
                    </a>
                  ) : null}
                  {user.role === "admin" ? (
                    <a href="/admin" className="hover:text-slate-900">
                      Quản trị
                    </a>
                  ) : null}
                  <span className="hidden text-slate-400 sm:inline">{user.email}</span>
                  <LogoutButton />
                </>
              ) : (
                <>
                  <a href="/login" className="hover:text-slate-900">
                    Đăng nhập
                  </a>
                  <a
                    href="/register"
                    className="rounded-lg bg-slate-900 px-3 py-1.5 font-medium text-white hover:bg-slate-800"
                  >
                    Đăng ký HR
                  </a>
                </>
              )}
            </nav>
          </div>
        </header>
        <main className="mx-auto max-w-5xl px-4 py-8">{children}</main>
        <footer className="border-t border-slate-200 bg-white py-6">
          <div className="mx-auto max-w-5xl px-4 text-sm text-slate-500">
            Remote Job Platform — Java/Spring Boot microservices
          </div>
        </footer>
      </body>
    </html>
  );
}
