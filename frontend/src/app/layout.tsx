import type { Metadata } from "next";

import "./globals.css";

const siteName = process.env.NEXT_PUBLIC_SITE_NAME ?? "Remote Job Platform";

export const metadata: Metadata = {
  title: {
    default: `${siteName} — Việc làm IT remote`,
    template: `%s | ${siteName}`,
  },
  description:
    "Tìm việc làm IT remote cho thị trường Việt Nam: lọc theo danh mục, tag, loại hình, lương và múi giờ.",
};

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="vi">
      <body className="min-h-screen antialiased">
        <header className="border-b border-slate-200 bg-white">
          <div className="mx-auto flex max-w-5xl items-center justify-between px-4 py-4">
            <a href="/" className="text-lg font-semibold text-slate-900">
              {siteName}
            </a>
            <nav className="text-sm text-slate-600">
              <a href="/" className="hover:text-slate-900">
                Việc làm
              </a>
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
