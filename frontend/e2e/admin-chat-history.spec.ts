import { expect, test, type Route } from "@playwright/test";

import { ADMIN_EMAIL, ADMIN_PASSWORD, loginUi } from "./helpers";

const LIST_PATTERN = /\/api\/admin\/chat-conversations(?:\?.*)?$/;
const DETAIL_PATTERN = /\/api\/admin\/chat-conversations\/[^/?]+(?:\?.*)?$/;

const CONVERSATION_ONE = {
  id: "11111111-1111-1111-1111-111111111111",
  created_at: "2026-12-18T02:00:00Z",
  updated_at: "2026-12-18T03:00:00Z",
  closed_at: null,
  locale: "vi",
  provider: "openai",
  model: "gpt-4o-mini",
  prompt_profile: "EXTERNAL",
  message_count: 2,
  last_mode: "TOOL",
  last_degraded: false,
  has_degraded: false,
  has_tools: true,
  first_message: "Tìm Java",
  last_message: "Có Java",
};

const CONVERSATION_TWO = {
  id: "22222222-2222-2222-2222-222222222222",
  created_at: "2026-12-18T01:00:00Z",
  updated_at: "2026-12-18T02:00:00Z",
  closed_at: null,
  locale: "vi",
  provider: "ollama",
  model: "qwen2.5:3b",
  prompt_profile: "LOCAL",
  message_count: 2,
  last_mode: "COUNT",
  last_degraded: false,
  has_degraded: false,
  has_tools: false,
  first_message: "Có bao nhiêu job Python?",
  last_message: "Hiện có 3 tin tuyển dụng công khai.",
};

function pageResponse(items: unknown[]) {
  return {
    items,
    page: 1,
    page_size: 20,
    total: items.length,
    total_pages: items.length > 0 ? 1 : 0,
  };
}

test.describe("Admin chat history", () => {
  test.skip(!ADMIN_EMAIL || !ADMIN_PASSWORD, "Cần E2E_ADMIN_EMAIL/E2E_ADMIN_PASSWORD");

  test("lists, filters, opens detail with prompt/tool trace and deletes conversation", async ({ page }) => {
    const listUrls: string[] = [];
    const detailIds: string[] = [];
    const deletedIds: string[] = [];

    await page.route(LIST_PATTERN, async (route: Route) => {
      const url = route.request().url();
      listUrls.push(url);
      const parsed = new URL(url);
      const provider = parsed.searchParams.get("provider");
      const items = provider === "openai" ? [CONVERSATION_ONE] : [CONVERSATION_ONE, CONVERSATION_TWO];
      await route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify(pageResponse(items)),
      });
    });

    await page.route(DETAIL_PATTERN, async (route: Route) => {
      const url = route.request().url();
      const id = url.split("/api/admin/chat-conversations/")[1]?.split("?")[0] ?? "";
      if (route.request().method() === "DELETE") {
        deletedIds.push(id);
        await route.fulfill({ status: 200, contentType: "application/json", body: "" });
        return;
      }
      detailIds.push(id);
      await route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({
          ...CONVERSATION_ONE,
          messages: [
            {
              id: 1,
              role: "user",
              content: "Tìm Java",
              citations: [],
              provider: null,
              model: null,
              prompt_profile: null,
              locale: "vi",
              mode: null,
              degraded: false,
              latency_ms: null,
              system_prompt: null,
              tool_trace: null,
              request_meta: null,
              created_at: "2026-12-18T03:00:00Z",
            },
            {
              id: 2,
              role: "assistant",
              content: "Có Java",
              citations: [{ id: 51, title: "Java Developer", url: "/jobs/java-developer-51" }],
              provider: "openai",
              model: "gpt-4o-mini",
              prompt_profile: "EXTERNAL",
              locale: "vi",
              mode: "TOOL",
              degraded: false,
              latency_ms: 120,
              system_prompt: "SYSTEM PROMPT SNAPSHOT",
              tool_trace: [
                {
                  id: "call_1",
                  name: "search_jobs",
                  arguments: "{\"query\":\"Java\"}",
                  result: "{\"total\":1}",
                },
              ],
              request_meta: { tool_used: true },
              created_at: "2026-12-18T03:00:01Z",
            },
          ],
        }),
      });
    });

    await loginUi(page, ADMIN_EMAIL, ADMIN_PASSWORD);
    await expect(page).toHaveURL(/\/vi\/admin$/);
    await expect(page.getByRole("link", { name: "Lịch sử chat" })).toBeVisible();
    await page.goto("/vi/admin/chat-history");

    await expect(page.getByRole("heading", { name: "Lịch sử chat", exact: true })).toBeVisible();
    await expect(page.getByText("Tìm Java", { exact: true })).toBeVisible();
    await expect(page.getByText("Có bao nhiêu job Python?", { exact: true })).toBeVisible();

    await page.getByLabel("Provider").selectOption("openai");
    await expect.poll(() => listUrls.some((url) => url.includes("provider=openai"))).toBe(true);
    await expect(page.getByText("Có bao nhiêu job Python?", { exact: true })).toHaveCount(0);

    await page.getByRole("button", { name: "Chi tiết" }).first().click();
    await expect(page.getByRole("heading", { name: "Chi tiết hội thoại" })).toBeVisible();
    expect(detailIds).toEqual([CONVERSATION_ONE.id]);
    await expect(page.getByText("Có Java", { exact: true })).toBeVisible();
    await expect(page.getByText("TOOL", { exact: true }).first()).toBeVisible();
    await expect(page.getByText("120 ms")).toBeVisible();
    const citation = page.getByRole("link", { name: "Java Developer" });
    await expect(citation).toHaveAttribute("href", "/vi/jobs/java-developer-51");

    await page.getByText("System prompt", { exact: true }).click();
    await expect(page.getByText("SYSTEM PROMPT SNAPSHOT")).toBeVisible();
    await page.getByText("Tool trace", { exact: true }).click();
    await expect(page.getByText("search_jobs").last()).toBeVisible();
    await page.getByText("Request meta", { exact: true }).click();
    await expect(page.getByText("tool_used").last()).toBeVisible();

    page.once("dialog", (dialog) => void dialog.accept());
    await page.getByRole("button", { name: "Xoá hội thoại" }).click();
    await expect(page.getByRole("heading", { name: "Lịch sử chat", exact: true })).toBeVisible();
    expect(deletedIds).toEqual([CONVERSATION_ONE.id]);
  });

  test("shows error then retries to empty list", async ({ page }) => {
    let attempts = 0;
    await page.route(LIST_PATTERN, async (route: Route) => {
      attempts += 1;
      if (attempts === 1) {
        await route.fulfill({
          status: 500,
          contentType: "application/json",
          body: JSON.stringify({ error: { code: "internal", message: "boom" } }),
        });
        return;
      }
      await route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify(pageResponse([])),
      });
    });

    await loginUi(page, ADMIN_EMAIL, ADMIN_PASSWORD);
    await expect(page).toHaveURL(/\/vi\/admin$/);
    await page.goto("/vi/admin/chat-history");

    await expect(page.getByRole("alert").getByText("Không tải được lịch sử chat")).toBeVisible();
    await page.getByRole("button", { name: "Thử lại" }).click();
    await expect(page.getByText("Không có hội thoại nào phù hợp.")).toBeVisible();
    expect(attempts).toBe(2);
  });
});
