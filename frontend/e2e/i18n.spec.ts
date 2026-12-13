import { expect, test } from "@playwright/test";

test.describe("i18n", () => {
  test("root redirects to the default Vietnamese locale", async ({ page }) => {
    await page.context().clearCookies();
    await page.goto("/");
    await expect(page).toHaveURL(/\/vi$/);
    await expect(page.getByRole("heading", { level: 1, name: "Việc làm IT remote" })).toBeVisible();
  });

  test("English pages render translated UI and hreflang", async ({ page }) => {
    await page.goto("/en");
    await expect(page.getByRole("heading", { level: 1, name: "Remote IT jobs" })).toBeVisible();

    const canonical = page.locator('link[rel="canonical"]');
    await expect(canonical).toHaveAttribute("href", /\/en$/);

    const langs = await page
      .locator('link[rel="alternate"]')
      .evaluateAll((nodes) =>
        nodes.map((node) => node.getAttribute("hreflang") ?? node.getAttribute("hrefLang")),
      );
    expect(langs).toEqual(expect.arrayContaining(["vi", "en"]));

    await page.goto("/en/login");
    await expect(page.getByRole("heading", { level: 1, name: "Sign in" })).toBeVisible();
  });

  test("language switcher keeps the current page", async ({ page }) => {
    await page.goto("/vi/login");
    await page.getByLabel("Language").selectOption("en");
    await expect(page).toHaveURL(/\/en\/login$/);
    await expect(page.getByRole("heading", { level: 1, name: "Sign in" })).toBeVisible();
    await page.context().clearCookies();
  });
});
