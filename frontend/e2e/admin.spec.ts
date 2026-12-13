import { expect, test } from "@playwright/test";

import { ADMIN_EMAIL, ADMIN_PASSWORD } from "./helpers";

test.describe("Admin area", () => {
  test.skip(!ADMIN_EMAIL || !ADMIN_PASSWORD, "Cần E2E_ADMIN_EMAIL/E2E_ADMIN_PASSWORD");

  test("admin logs in and sees moderation screens", async ({ page }) => {
    await page.goto("/login");
    await page.locator("#email").fill(ADMIN_EMAIL);
    await page.locator("#password").fill(ADMIN_PASSWORD);
    await page.getByRole("button", { name: "Đăng nhập" }).click();

    await expect(page).toHaveURL(/\/$/);

    await page.goto("/admin");
    await expect(page.getByRole("heading", { name: "Quản trị" })).toBeVisible();
    await expect(page.getByText("Quản lý HR").first()).toBeVisible();
    await expect(page.getByText("Kiểm duyệt tin").first()).toBeVisible();

    await page.goto("/admin/hr");
    await expect(page.getByRole("heading", { name: "Quản lý HR" })).toBeVisible();

    await page.goto("/admin/jobs");
    await expect(page.getByRole("heading", { name: "Kiểm duyệt tin" })).toBeVisible();
    await expect(page.getByRole("link", { name: "Chờ duyệt" })).toBeVisible();

    await page.goto("/admin/catalog");
    await expect(page.getByRole("heading", { name: "Danh mục & Tag" })).toBeVisible();
    await expect(page.getByRole("heading", { name: "Danh mục", exact: true })).toBeVisible();
    await expect(page.getByRole("heading", { name: "Tag", exact: true })).toBeVisible();
  });

  test("HR cannot open admin area", async ({ page, request }) => {
    const email = `e2e.admin.guard.${Date.now()}@example.com`;
    await request.post("/api/auth/register", {
      data: { name: "Guard HR", email, password: "e2eSecret123", company_name: "Guard Corp" },
    });

    await page.goto("/login");
    await page.locator("#email").fill(email);
    await page.locator("#password").fill("e2eSecret123");
    await page.getByRole("button", { name: "Đăng nhập" }).click();
    await expect(page).toHaveURL(/\/hr$/);

    await page.goto("/admin");
    await expect(page).toHaveURL(/\/admin\/not-allowed$/);
  });
});
