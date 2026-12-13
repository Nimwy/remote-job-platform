import { cookies } from "next/headers";
import { redirect } from "next/navigation";

import { ApiError, getMe } from "@/lib/api";
import type { CurrentUser } from "@/types/api";

/** Đọc cookie hiện tại để chuyển tiếp sang backend khi SSR. */
export async function cookieHeader(): Promise<string> {
  const store = await cookies();
  return store.toString();
}

/** Trả về user hiện tại hoặc null (không redirect). */
export async function currentUser(): Promise<CurrentUser | null> {
  try {
    return await getMe(await cookieHeader());
  } catch (error) {
    if (error instanceof ApiError && (error.status === 401 || error.status === 403)) {
      return null;
    }
    throw error;
  }
}

/** Bắt buộc đăng nhập; chưa đăng nhập thì về /login. */
export async function requireUser(next?: string): Promise<CurrentUser> {
  const user = await currentUser();
  if (!user) {
    redirect(next ? `/login?next=${encodeURIComponent(next)}` : "/login");
  }
  return user;
}

/** Bắt buộc HR đang ACTIVE. */
export async function requireActiveHr(next?: string): Promise<CurrentUser> {
  const user = await requireUser(next);
  if (user.role !== "hr") {
    redirect("/hr/not-allowed");
  }
  return user;
}

/** Bắt buộc tài khoản Admin. */
export async function requireAdmin(next?: string): Promise<CurrentUser> {
  const user = await requireUser(next);
  if (user.role !== "admin") {
    redirect("/admin/not-allowed");
  }
  return user;
}
