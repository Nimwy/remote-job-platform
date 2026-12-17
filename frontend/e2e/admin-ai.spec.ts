import { expect, test } from "@playwright/test";

import { ADMIN_EMAIL, ADMIN_PASSWORD, loginUi } from "./helpers";

type SettingsPayload = {
  provider: string;
  base_url: string;
  model: string;
  enabled: boolean;
  tool_calling_enabled: boolean;
  api_key_configured: boolean;
  api_key_masked: string | null;
  source: string;
  updated_at: string | null;
};

const ENV_SETTINGS: SettingsPayload = {
  provider: "ollama",
  base_url: "http://172.25.240.1:11434/v1",
  model: "qwen2.5:3b",
  enabled: true,
  tool_calling_enabled: true,
  api_key_configured: true,
  api_key_masked: "••••lama",
  source: "env",
  updated_at: null,
};

test.describe("Admin AI settings", () => {
  test.skip(!ADMIN_EMAIL || !ADMIN_PASSWORD, "Cần E2E_ADMIN_EMAIL/E2E_ADMIN_PASSWORD");

  test("tests connection then saves OpenAI settings without exposing key", async ({ page }) => {
    let current: SettingsPayload = { ...ENV_SETTINGS };
    const calls: { method: string; path: string; body: unknown }[] = [];

    await page.route("**/api/admin/chat-settings**", async (route) => {
      const request = route.request();
      const method = request.method();
      const path = new URL(request.url()).pathname;
      const body = request.postDataJSON?.() ?? null;
      calls.push({ method, path, body });

      if (path.endsWith("/test") && method === "POST") {
        await route.fulfill({
          status: 200,
          contentType: "application/json",
          body: JSON.stringify({ ok: true, latency_ms: 123, message: "Kết nối thành công" }),
        });
        return;
      }
      if (method === "GET") {
        await route.fulfill({
          status: 200,
          contentType: "application/json",
          body: JSON.stringify(current),
        });
        return;
      }
      if (method === "PUT") {
        const payload = body as {
          provider: string;
          base_url: string;
          model: string;
          enabled?: boolean;
          tool_calling_enabled?: boolean;
        };
        current = {
          provider: payload.provider,
          base_url: payload.base_url,
          model: payload.model,
          enabled: payload.enabled ?? true,
          tool_calling_enabled: payload.tool_calling_enabled ?? true,
          api_key_configured: true,
          api_key_masked: "••••1234",
          source: "db",
          updated_at: "2026-12-17T03:00:00Z",
        };
        await route.fulfill({
          status: 200,
          contentType: "application/json",
          body: JSON.stringify(current),
        });
        return;
      }
      await route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify(current),
      });
    });

    await loginUi(page, ADMIN_EMAIL, ADMIN_PASSWORD);
    await expect(page).toHaveURL(/\/vi\/admin$/);
    await expect(page.getByRole("link", { name: "Cài đặt AI" })).toBeVisible();
    await page.goto("/vi/admin/ai");

    await expect(page.getByRole("heading", { name: "Cài đặt model AI" })).toBeVisible();
    await expect(page.getByText(".env (fallback)")).toBeVisible();
    await expect(page.getByText("qwen2.5:3b").first()).toBeVisible();

    const saveButton = page.getByRole("button", { name: "Lưu cấu hình" });
    const testButton = page.getByRole("button", { name: "Kiểm tra kết nối" });
    await expect(saveButton).toBeDisabled();

    await page.getByRole("button", { name: "OpenAI", exact: true }).click();
    await expect(page.locator("#ai-base-url")).toHaveValue("https://api.openai.com/v1");
    await expect(page.locator("#ai-model")).toHaveValue("gpt-4o-mini");
    await expect(page.locator("#ai-tool-calling")).toBeChecked();
    await expect(page.getByText("Cần nhập API key cho provider này trước khi kiểm tra kết nối.")).toBeVisible();
    await expect(testButton).toBeDisabled();

    await page.locator("#ai-api-key").fill("sk-test-ui-1234");
    await expect(testButton).toBeEnabled();
    await testButton.click();

    await expect(page.getByText("Kết nối thành công (123 ms). Bạn có thể lưu cấu hình.")).toBeVisible();
    await expect(saveButton).toBeEnabled();
    await saveButton.click();

    await expect(page.getByText("Đã lưu cấu hình AI")).toBeVisible();
    await expect(page.getByText("DB (Admin lưu)")).toBeVisible();
    await expect(page.getByText("Đã cấu hình (••••1234)")).toBeVisible();
    await expect(page.locator("#ai-api-key")).toHaveValue("");
    await expect(page.getByText("sk-test-ui-1234")).toHaveCount(0);

    const testCall = calls.find((call) => call.method === "POST" && call.path.endsWith("/test"));
    expect(testCall?.body).toMatchObject({
      provider: "openai",
      base_url: "https://api.openai.com/v1",
      model: "gpt-4o-mini",
      api_key: "sk-test-ui-1234",
    });
    const saveCall = calls.find((call) => call.method === "PUT");
    expect(saveCall?.body).toMatchObject({
      provider: "openai",
      base_url: "https://api.openai.com/v1",
      model: "gpt-4o-mini",
      api_key: "sk-test-ui-1234",
      enabled: true,
      tool_calling_enabled: true,
    });
  });

  test("keeps save disabled on failed test and after editing tested fields", async ({ page }) => {
    let attempts = 0;
    await page.route("**/api/admin/chat-settings**", async (route) => {
      const request = route.request();
      const path = new URL(request.url()).pathname;
      if (path.endsWith("/test") && request.method() === "POST") {
        attempts += 1;
        if (attempts === 1) {
          await route.fulfill({
            status: 422,
            contentType: "application/json",
            body: JSON.stringify({
              error: { code: "chat.test_failed", message: "boom" },
            }),
          });
          return;
        }
        await route.fulfill({
          status: 200,
          contentType: "application/json",
          body: JSON.stringify({ ok: true, latency_ms: 45, message: "Kết nối thành công" }),
        });
        return;
      }
      await route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({ ...ENV_SETTINGS, provider: "ollama", api_key_configured: false, api_key_masked: null }),
      });
    });

    await loginUi(page, ADMIN_EMAIL, ADMIN_PASSWORD);
    await expect(page).toHaveURL(/\/vi\/admin$/);
    await page.goto("/vi/admin/ai");
    await expect(page.getByRole("heading", { name: "Cài đặt model AI" })).toBeVisible();

    const saveButton = page.getByRole("button", { name: "Lưu cấu hình" });
    const testButton = page.getByRole("button", { name: "Kiểm tra kết nối" });

    await page.getByRole("button", { name: "OpenAI", exact: true }).click();
    await page.locator("#ai-api-key").fill("sk-test-fail-1234");
    await testButton.click();

    await expect(page.getByRole("alert").getByText("Không kết nối được tới model đã chọn")).toBeVisible();
    await expect(saveButton).toBeDisabled();

    await testButton.click();
    await expect(page.getByText("Kết nối thành công (45 ms). Bạn có thể lưu cấu hình.")).toBeVisible();
    await expect(saveButton).toBeEnabled();

    await page.locator("#ai-model").fill("gpt-4o");
    await expect(saveButton).toBeDisabled();
    await expect(page.getByText("Kết nối thành công (45 ms). Bạn có thể lưu cấu hình.")).toHaveCount(0);
  });
});
