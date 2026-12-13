import { localeRedirect } from "@/lib/auth";

export default async function AdminPendingPage() {
  await localeRedirect("/admin/jobs?status=pending");
}
