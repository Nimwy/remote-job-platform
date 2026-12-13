import type { NextConfig } from "next";
import createNextIntlPlugin from "next-intl/plugin";

const apiBase = process.env.API_INTERNAL_URL ?? "http://localhost:8080";
const authBase = process.env.AUTH_INTERNAL_URL ?? "http://localhost:8081";

const nextConfig: NextConfig = {
  // Chỉ dùng standalone khi build cho Docker (NEXT_STANDALONE=1).
  ...(process.env.NEXT_STANDALONE === "1" ? { output: "standalone" as const } : {}),
  // next-intl nạp messages động; trace để standalone image có file dịch.
  outputFileTracingIncludes: {
    "/**/*": ["./messages/**/*.json"],
  },
  // Trình duyệt gọi cùng origin "/api/..." → Next proxy sang service.
  // Nhờ vậy cookie HttpOnly hoạt động mà không cần CORS, và CSRF origin check
  // của backend thấy origin http://localhost:3000 (nằm trong allowlist).
  async rewrites() {
    return [
      { source: "/api/auth/:path*", destination: `${authBase}/api/auth/:path*` },
      { source: "/api/admin/users/:path*", destination: `${authBase}/api/admin/users/:path*` },
      { source: "/api/hr/profile", destination: `${authBase}/api/hr/profile` },
      { source: "/api/:path*", destination: `${apiBase}/api/:path*` },
    ];
  },
};

const withNextIntl = createNextIntlPlugin();

export default withNextIntl(nextConfig);
