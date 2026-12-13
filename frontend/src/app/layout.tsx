import type { Metadata } from "next";
import { getLocale, getTranslations } from "next-intl/server";

import { SITE_NAME, SITE_URL } from "@/lib/site";

import "./globals.css";

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations("metadata");
  return {
    metadataBase: new URL(SITE_URL),
    title: {
      default: t("siteTitle"),
      template: `%s | ${SITE_NAME}`,
    },
    description: t("siteDescription"),
    robots: { index: true, follow: true },
  };
}

export default async function RootLayout({ children }: { children: React.ReactNode }) {
  const locale = await getLocale();

  return (
    <html lang={locale}>
      <body className="min-h-screen antialiased">{children}</body>
    </html>
  );
}
