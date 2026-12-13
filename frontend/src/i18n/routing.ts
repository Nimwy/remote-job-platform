import { defineRouting } from "next-intl/routing";

export const routing = defineRouting({
  locales: ["vi", "en"],
  defaultLocale: "vi",
  // Mọi URL đều có prefix locale (/vi/..., /en/...); "/" redirect sang /vi.
  localePrefix: "always",
  // "/" luôn về tiếng Việt, không phụ thuộc Accept-Language/cookie của trình duyệt.
  localeDetection: false,
});

export type Locale = (typeof routing.locales)[number];
