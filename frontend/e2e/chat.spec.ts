import { expect, test, type Locator, type Page, type Route } from "@playwright/test";

const CHAT_STORAGE_KEY = "rjp:chat:v1";
const ANSWER = "Có việc Java Developer tại Test Corp, lương 1000-2000 USD.";
const CITATION = { id: 6, title: "Java Developer", url: "/jobs/java-developer-6" };

type ChatHistoryPayload = {
  role: string;
  content: string;
  citations?: typeof CITATION[];
};

type ChatPayload = {
  message: string;
  locale?: string;
  history?: ChatHistoryPayload[];
};

async function mockChat(page: Page, calls: ChatPayload[] = []) {
  await page.route("**/api/chat", async (route: Route) => {
    calls.push(route.request().postDataJSON() as ChatPayload);
    await route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify({ answer: ANSWER, citations: [CITATION], degraded: false }),
    });
  });
}

function launcher(page: Page) {
  return page.getByRole("button", { name: "Mở trợ lý việc làm" });
}

async function openChat(page: Page) {
  await launcher(page).click();
  const dialog = page.getByRole("dialog", { name: "Trợ lý việc làm" });
  await expect(dialog).toBeVisible();
  return dialog;
}

async function sendMessage(dialog: Locator, text: string) {
  const input = dialog.getByRole("textbox", { name: "Nhập câu hỏi..." });
  await input.fill(text);
  await input.press("Enter");
}

test.describe("Chat widget", () => {
  test("shows on public pages and hides on auth/private routes", async ({ page }) => {
    await page.goto("/vi");
    await expect(launcher(page)).toBeVisible();

    await page.goto("/vi/jobs");
    await expect(launcher(page)).toBeVisible();

    await page.goto("/vi/login");
    await expect(page.getByRole("button", { name: "Mở trợ lý việc làm" })).toHaveCount(0);

    await page.goto("/vi/register");
    await expect(page.getByRole("button", { name: "Mở trợ lý việc làm" })).toHaveCount(0);

    await page.goto("/vi/hr");
    await expect(page).toHaveURL(/\/vi\/login/);
    await expect(page.getByRole("button", { name: "Mở trợ lý việc làm" })).toHaveCount(0);

    await page.goto("/vi/admin");
    await expect(page).toHaveURL(/\/vi\/login/);
    await expect(page.getByRole("button", { name: "Mở trợ lý việc làm" })).toHaveCount(0);
  });

  test("sends a message, shows typing state, answer and citation link", async ({ page }) => {
    const calls: ChatPayload[] = [];
    let release!: () => void;
    const gate = new Promise<void>((resolve) => {
      release = resolve;
    });
    await page.route("**/api/chat", async (route) => {
      calls.push(route.request().postDataJSON() as ChatPayload);
      await gate;
      await route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({ answer: ANSWER, citations: [CITATION], degraded: false }),
      });
    });

    await page.goto("/vi");
    const dialog = await openChat(page);
    await expect(dialog.getByText("Trợ lý AI", { exact: true })).toBeVisible();

    await sendMessage(dialog, "Có việc Java remote không?");
    await expect(dialog.getByLabel("Đang trả lời...")).toBeVisible();
    await expect(dialog.getByText("Có việc Java remote không?").last()).toBeVisible();

    release();
    await expect(dialog.getByText(ANSWER)).toBeVisible();
    const citation = dialog.getByRole("link", { name: CITATION.title });
    await expect(citation).toBeVisible();
    await expect(citation).toHaveAttribute("href", `/vi${CITATION.url}`);

    expect(calls).toHaveLength(1);
    expect(calls[0].message).toBe("Có việc Java remote không?");
    expect(calls[0].locale).toBe("vi");
    expect(calls[0].history).toEqual([]);
  });

  test("sends assistant citations in history for follow-up questions", async ({ page }) => {
    const calls: ChatPayload[] = [];
    await page.route("**/api/chat", async (route) => {
      const payload = route.request().postDataJSON() as ChatPayload;
      calls.push(payload);
      const followUp = payload.message === "job đó yêu cầu gì?";
      await route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({
          answer: followUp ? "Yêu cầu: 3 năm Java." : ANSWER,
          citations: [CITATION],
          degraded: false,
        }),
      });
    });

    await page.goto("/vi");
    const dialog = await openChat(page);
    await sendMessage(dialog, "Tìm Java");
    await expect(dialog.getByText(ANSWER)).toBeVisible();

    await sendMessage(dialog, "job đó yêu cầu gì?");
    await expect(dialog.getByText("Yêu cầu: 3 năm Java.")).toBeVisible();

    expect(calls).toHaveLength(2);
    expect(calls[1].history).toHaveLength(2);
    const assistantHistory = calls[1].history?.[1];
    expect(assistantHistory?.role).toBe("assistant");
    expect(assistantHistory?.citations).toEqual([CITATION]);
    expect(calls[1].history?.[0]).toEqual({ role: "user", content: "Tìm Java" });
  });

  test("minimizes, keeps conversation and Esc closes the panel", async ({ page }) => {
    const calls: ChatPayload[] = [];
    await mockChat(page, calls);
    await page.goto("/vi");
    let dialog = await openChat(page);

    await sendMessage(dialog, "Tìm Java");
    await expect(dialog.getByText(ANSWER)).toBeVisible();

    await dialog.getByRole("button", { name: "Thu nhỏ" }).click();
    await expect(page.getByRole("dialog")).toHaveCount(0);
    await expect(launcher(page)).toBeVisible();

    dialog = await openChat(page);
    await expect(dialog.getByText("Tìm Java", { exact: true })).toBeVisible();
    await expect(dialog.getByText(ANSWER)).toBeVisible();

    await page.keyboard.press("Escape");
    await expect(page.getByRole("dialog")).toHaveCount(0);
    await expect(launcher(page)).toBeVisible();
  });

  test("persists history across refresh and new tab, clears when session cookie is gone", async ({
    page,
    context,
  }) => {
    const calls: ChatPayload[] = [];
    await mockChat(page, calls);
    await page.goto("/vi");
    let dialog = await openChat(page);

    await sendMessage(dialog, "Tìm Java");
    await expect(dialog.getByText(ANSWER)).toBeVisible();

    const stored = await page.evaluate((key) => localStorage.getItem(key), CHAT_STORAGE_KEY);
    expect(stored).toBeTruthy();
    expect(JSON.parse(stored ?? "[]")).toHaveLength(2);
    expect((await context.cookies()).some((cookie) => cookie.name === "rjp_chat_session")).toBe(true);

    await page.reload();
    dialog = await openChat(page);
    await expect(dialog.getByText("Tìm Java", { exact: true })).toBeVisible();
    await expect(dialog.getByText(ANSWER)).toBeVisible();

    const secondPage = await context.newPage();
    await secondPage.goto("/vi");
    const secondDialog = await openChat(secondPage);
    await expect(secondDialog.getByText("Tìm Java", { exact: true })).toBeVisible();
    await expect(secondDialog.getByText(ANSWER)).toBeVisible();
    await secondPage.close();

    await context.clearCookies();
    await page.reload();
    dialog = await openChat(page);
    await expect(dialog.getByText("Tìm Java", { exact: true })).toHaveCount(0);
    await expect(dialog.getByText(/Xin chào!/)).toBeVisible();
    expect(await page.evaluate((key) => localStorage.getItem(key), CHAT_STORAGE_KEY)).toBeNull();
    expect((await context.cookies()).some((cookie) => cookie.name === "rjp_chat_session")).toBe(true);
  });

  test("sends at most 9 history messages but keeps the full conversation", async ({ page }) => {
    const calls: ChatPayload[] = [];
    await page.route("**/api/chat", async (route) => {
      const payload = route.request().postDataJSON() as ChatPayload;
      calls.push(payload);
      await route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({
          answer: `Trả lời cho ${payload.message}`,
          citations: [],
          degraded: false,
        }),
      });
    });

    await page.goto("/vi");
    const dialog = await openChat(page);

    for (let index = 1; index <= 6; index++) {
      const question = `Câu hỏi ${index}`;
      await sendMessage(dialog, question);
      await expect(dialog.getByText(`Trả lời cho ${question}`, { exact: true })).toBeVisible();
    }

    expect(calls).toHaveLength(6);
    expect(calls[0].history).toEqual([]);
    for (const call of calls) {
      expect((call.history ?? []).length).toBeLessThanOrEqual(9);
      for (const entry of call.history ?? []) {
        expect(Object.keys(entry).sort()).toEqual(["content", "role"]);
      }
    }
    expect(calls[5].message).toBe("Câu hỏi 6");
    expect(calls[5].history).toHaveLength(9);
    expect(calls[5].history?.[0]).toEqual({ role: "assistant", content: "Trả lời cho Câu hỏi 1" });
    expect(calls[5].history?.[1]).toEqual({ role: "user", content: "Câu hỏi 2" });
    expect(calls[5].history?.[8]).toEqual({ role: "assistant", content: "Trả lời cho Câu hỏi 5" });

    const stored = JSON.parse(
      (await page.evaluate((key) => localStorage.getItem(key), CHAT_STORAGE_KEY)) ?? "[]",
    ) as { role: string; content: string }[];
    expect(stored).toHaveLength(12);
    expect(stored[0]).toMatchObject({ role: "user", content: "Câu hỏi 1" });
    expect(stored[1]).toMatchObject({ role: "assistant", content: "Trả lời cho Câu hỏi 1" });
    expect(stored[10]).toMatchObject({ role: "user", content: "Câu hỏi 6" });
    expect(stored[11]).toMatchObject({ role: "assistant", content: "Trả lời cho Câu hỏi 6" });
  });

  test("shows error, retries without duplicating the user message and badges unread replies", async ({
    page,
  }) => {
    let attempts = 0;
    let release!: () => void;
    const gate = new Promise<void>((resolve) => {
      release = resolve;
    });
    await page.route("**/api/chat", async (route) => {
      attempts += 1;
      if (attempts === 1) {
        await route.fulfill({
          status: 500,
          contentType: "application/json",
          body: JSON.stringify({ error: { code: "internal", message: "boom" } }),
        });
        return;
      }
      await gate;
      await route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({ answer: ANSWER, citations: [CITATION], degraded: false }),
      });
    });

    await page.goto("/vi");
    const dialog = await openChat(page);
    await sendMessage(dialog, "Tìm Java");

    const alert = dialog.getByRole("alert");
    await expect(alert).toBeVisible();
    await expect(alert.getByText("Không gửi được tin nhắn. Vui lòng thử lại.")).toBeVisible();
    await expect(dialog.getByText("Tìm Java", { exact: true })).toHaveCount(1);

    await alert.getByRole("button", { name: "Thử lại" }).click();
    await expect(dialog.getByLabel("Đang trả lời...")).toBeVisible();
    await dialog.getByRole("button", { name: "Thu nhỏ" }).click();
    await expect(page.getByRole("dialog")).toHaveCount(0);

    release();
    const unreadLauncher = page.getByRole("button", {
      name: "Mở trợ lý việc làm (1 tin chưa đọc)",
    });
    await expect(unreadLauncher).toBeVisible();
    await unreadLauncher.click();
    await expect(page.getByRole("dialog").getByText(ANSWER)).toBeVisible();
    await expect(page.getByRole("dialog").getByText("Tìm Java", { exact: true })).toHaveCount(1);
    expect(attempts).toBe(2);
  });

  test("works on mobile viewport", async ({ page }) => {
    const calls: ChatPayload[] = [];
    await mockChat(page, calls);
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto("/vi");

    const dialog = await openChat(page);
    const box = await dialog.boundingBox();
    expect(box?.width).toBeCloseTo(390, 0);
    expect(box?.height).toBeCloseTo(844, 0);

    await sendMessage(dialog, "Tìm Java");
    await expect(dialog.getByText(ANSWER)).toBeVisible();
    await page.keyboard.press("Escape");
    await expect(page.getByRole("dialog")).toHaveCount(0);
  });

  test("renders English UI and sends locale en", async ({ page }) => {
    const calls: ChatPayload[] = [];
    await mockChat(page, calls);
    await page.goto("/en");

    const dialog = await page
      .getByRole("button", { name: "Open job assistant" })
      .click()
      .then(() => page.getByRole("dialog", { name: "Job Assistant" }));
    await expect(dialog).toBeVisible();
    await expect(dialog.getByText(/Hi! I can help you find remote jobs/)).toBeVisible();

    const input = dialog.getByRole("textbox", { name: "Type a question..." });
    await input.fill("Find Java jobs");
    await input.press("Enter");
    await expect(dialog.getByText(/Có việc Java Developer/)).toBeVisible();
    const citation = dialog.getByRole("link", { name: CITATION.title });
    await expect(citation).toHaveAttribute("href", `/en${CITATION.url}`);
    expect(calls[0].locale).toBe("en");
    await expect(dialog.getByRole("button", { name: "Minimize" })).toBeVisible();
  });

  test("renders bold, bullets and internal links from assistant answers safely", async ({ page }) => {
    await page.route("**/api/chat", async (route) => {
      await route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({
          answer: "**Ưu tiên**\n- [Java Developer](/jobs/java-developer-6)\n- <script>alert(1)</script>",
          citations: [],
          degraded: false,
        }),
      });
    });

    await page.goto("/vi");
    const dialog = await openChat(page);
    await sendMessage(dialog, "Tìm Java");
    await expect(dialog.getByText("Ưu tiên", { exact: true })).toBeVisible();
    const link = dialog.getByRole("link", { name: "Java Developer" });
    await expect(link).toHaveAttribute("href", "/vi/jobs/java-developer-6");
    await expect(dialog.getByText("<script>alert(1)</script>")).toBeVisible();
    await expect(dialog.locator("script")).toHaveCount(0);
  });
});
