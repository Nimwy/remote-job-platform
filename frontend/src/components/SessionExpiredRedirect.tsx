"use client";

import { useEffect } from "react";

import { useRouter } from "@/i18n/navigation";
import { setSessionExpiredHandler } from "@/lib/api";

/** Điều hướng về trang đăng nhập (giữ locale) khi client API nhận 401. */
export function SessionExpiredRedirect() {
  const router = useRouter();

  useEffect(() => {
    setSessionExpiredHandler(() => router.replace("/login"));
    return () => setSessionExpiredHandler(null);
  }, [router]);

  return null;
}
