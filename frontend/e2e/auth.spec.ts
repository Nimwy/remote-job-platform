import { expect, test } from "@playwright/test";

test.describe("Auth guards", () => {
  test("anonymous is redirected from /hr to login", async ({ page }) => {
    await page.goto("/hr");
    await expect(page).toHaveURL(/\/login\?next=%2Fhr/);
    await expect(page.getByRole("heading", { name: "Đăng nhập" })).toBeVisible();
  });

  test("anonymous is redirected from /admin to login", async ({ page }) => {
    await page.goto("/admin");
    await expect(page).toHaveURL(/\/login\?next=%2Fadmin/);
  });

  test("wrong credentials show an error", async ({ page }) => {
    await page.goto("/login");
    await page.locator("#email").fill("no-such-user@example.com");
    await page.locator("#password").fill("wrong-password");
    await page.getByRole("button", { name: "Đăng nhập" }).click();

    await expect(page.getByText("Email hoặc mật khẩu không đúng")).toBeVisible();
  });
});
