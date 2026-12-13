import type { Metadata } from "next";
import { getLocale, getTranslations } from "next-intl/server";

import { localeAlternates } from "@/lib/site";

import HomePage from "../page";

type SearchParams = Record<string, string | string[] | undefined>;

export async function generateMetadata(): Promise<Metadata> {
  const [t, locale] = await Promise.all([getTranslations("home"), getLocale()]);
  return {
    title: t("allJobs"),
    description: t("subtitle"),
    alternates: localeAlternates(locale, "/jobs"),
  };
}

export default function JobsPage({
  searchParams,
}: {
  searchParams: Promise<SearchParams>;
}) {
  return <HomePage searchParams={searchParams} basePath="/jobs" />;
}
