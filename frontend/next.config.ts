import type { NextConfig } from "next";
import createNextIntlPlugin from "next-intl/plugin";

const jobApiUrl = process.env.JOB_API_URL ?? "http://localhost:8080";
const authApiUrl = process.env.AUTH_API_URL ?? "http://localhost:8081";

const nextConfig: NextConfig = {
  // Chỉ dùng standalone khi build cho Docker (NEXT_STANDALONE=1).
  ...(process.env.NEXT_STANDALONE === "1" ? { output: "standalone" as const } : {}),
  // next-intl nạp messages động; trace để standalone image có file dịch.
  outputFileTracingIncludes: {
    "/**/*": ["./messages/**/*.json"],
  },
  // Browser gọi cùng origin "/api/..." → Next proxy sang service Java tương ứng.
  // Nhờ vậy cookie HttpOnly hoạt động same-origin, không cần CORS, và CSRF origin check
  // của backend thấy origin http://localhost:3000.
  async rewrites() {
    return [
      { source: "/api/auth/:path*", destination: `${authApiUrl}/api/auth/:path*` },
      { source: "/api/admin/users/:path*", destination: `${authApiUrl}/api/admin/users/:path*` },
      { source: "/api/hr/profile", destination: `${authApiUrl}/api/hr/profile` },
      { source: "/api/:path*", destination: `${jobApiUrl}/api/:path*` },
    ];
  },
};

const withNextIntl = createNextIntlPlugin();

export default withNextIntl(nextConfig);
