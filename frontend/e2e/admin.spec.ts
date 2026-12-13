import { expect, test } from "@playwright/test";

import { ADMIN_EMAIL, ADMIN_PASSWORD, E2E_LOCALE, lp } from "./helpers";

test.describe("Admin area", () => {
  test.skip(!ADMIN_EMAIL || !ADMIN_PASSWORD, "Cần E2E_ADMIN_EMAIL/E2E_ADMIN_PASSWORD");

  test("admin logs in and sees moderation screens", async ({ page }) => {
    await page.goto(lp("/login"));
    await page.locator("#email").fill(ADMIN_EMAIL);
    await page.locator("#password").fill(ADMIN_PASSWORD);
    await page.getByRole("button", { name: "Đăng nhập" }).click();

    await expect(page).toHaveURL(new RegExp(`/${E2E_LOCALE}$`));

    await page.goto(lp("/admin"));
    await expect(page.getByRole("heading", { name: "Quản trị" })).toBeVisible();
    await expect(page.getByText("Quản lý HR").first()).toBeVisible();
    await expect(page.getByText("Kiểm duyệt tin").first()).toBeVisible();

    await page.goto(lp("/admin/hr"));
    await expect(page.getByRole("heading", { name: "Quản lý HR" })).toBeVisible();

    await page.goto(lp("/admin/jobs"));
    await expect(page.getByRole("heading", { name: "Kiểm duyệt tin" })).toBeVisible();
    await expect(page.getByRole("link", { name: "Chờ duyệt" })).toBeVisible();

    await page.goto(lp("/admin/pending"));
    await expect(page).toHaveURL(new RegExp(`/${E2E_LOCALE}/admin/jobs\\?status=pending$`));
    await expect(page.getByRole("heading", { name: "Kiểm duyệt tin" })).toBeVisible();

    await page.goto(lp("/admin/catalog"));
    await expect(page.getByRole("heading", { name: "Danh mục & Tag" })).toBeVisible();
    await expect(page.getByRole("heading", { name: "Danh mục", exact: true })).toBeVisible();
    await expect(page.getByRole("heading", { name: "Tag", exact: true })).toBeVisible();
  });

  test("HR cannot open admin area", async ({ page, request }) => {
    const email = `e2e.admin.guard.${Date.now()}@example.com`;
    await request.post("/api/auth/register", {
      data: { name: "Guard HR", email, password: "e2eSecret123", company_name: "Guard Corp" },
    });

    await page.goto(lp("/login"));
    await page.locator("#email").fill(email);
    await page.locator("#password").fill("e2eSecret123");
    await page.getByRole("button", { name: "Đăng nhập" }).click();
    await expect(page).toHaveURL(new RegExp(`/${E2E_LOCALE}/hr$`));

    await page.goto(lp("/admin"));
    await expect(page).toHaveURL(new RegExp(`/${E2E_LOCALE}/admin/not-allowed$`));
  });
});
