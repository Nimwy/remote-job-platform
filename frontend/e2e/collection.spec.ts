import { expect, test } from "@playwright/test";

import {
  ADMIN_EMAIL,
  ADMIN_PASSWORD,
  ensureTag,
  loginApi,
  lp,
  seedApprovedJobOnly,
  uniqueSuffix,
} from "./helpers";

test.describe("Category and tag pages", () => {
  test.skip(!ADMIN_EMAIL || !ADMIN_PASSWORD, "Cần E2E_ADMIN_EMAIL/E2E_ADMIN_PASSWORD");

  test("category page lists its job with CollectionPage JSON-LD", async ({ page, request }) => {
    await loginApi(request, ADMIN_EMAIL, ADMIN_PASSWORD);
    const title = `E2E Category Job ${uniqueSuffix()}`;
    const created = await seedApprovedJobOnly(request, title);
    const job = created as typeof created & {
      category: { name: string; slug: string };
    };

    await page.goto(lp(`/category/${job.category.slug}`));
    const heading = page.getByRole("heading", { level: 1 });
    await expect(heading).toContainText(job.category.name);
    await expect(page.getByRole("link", { name: title })).toBeVisible();

    const jsonLd = await page.locator('script[type="application/ld+json"]').allTextContents();
    expect(jsonLd.join(" ")).toContain('"CollectionPage"');
    expect(jsonLd.join(" ")).toContain('"ItemList"');
  });

  test("tag page lists jobs and links from job cards", async ({ page, request }) => {
    await loginApi(request, ADMIN_EMAIL, ADMIN_PASSWORD);
    const tag = await ensureTag(request);
    const title = `E2E Tag Job ${uniqueSuffix()}`;
    await seedApprovedJobOnly(request, title, { tagIds: [tag.id] });

    await page.goto(lp(`/tag/${tag.slug}`));
    const heading = page.getByRole("heading", { level: 1 });
    await expect(heading).toContainText(tag.name);
    await expect(page.getByRole("link", { name: title })).toBeVisible();

    const link = page.getByRole("link", { name: tag.name, exact: true }).first();
    await expect(link).toHaveAttribute("href", lp(`/tag/${tag.slug}`));

    const jsonLd = await page.locator('script[type="application/ld+json"]').allTextContents();
    expect(jsonLd.join(" ")).toContain('"CollectionPage"');
  });

  test("unknown category slug returns 404", async ({ page }) => {
    const response = await page.goto(lp(`/category/no-such-${uniqueSuffix()}`));
    expect(response?.status()).toBe(404);
  });
});
