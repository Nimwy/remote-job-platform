import { expect, test, type Locator, type Page } from "@playwright/test";

const CITATION = { id: 6, title: "Java Developer", url: "/jobs/java-developer-6" };
const ANSWER = "Có việc Java Developer tại Test Corp, lương 1000-2000 USD.";
const CHAT_HISTORY_PATTERN = /\/api\/chat\/history(?:\?.*)?$/;
const CHAT_STREAM_PATTERN = /\/api\/chat\/stream(?:\?.*)?$/;

function sseEvent(event: string, data: unknown) {
  return `event: ${event}\ndata: ${JSON.stringify(data)}\n\n`;
}

function sseAnswer(answer: string, citations: typeof CITATION[] = [CITATION]) {
  return [
    sseEvent("meta", { conversation_id: "e2e" }),
    sseEvent("status", { stage: "thinking" }),
    sseEvent("delta", { text: answer }),
    sseEvent("done", {
      answer,
      citations,
      degraded: false,
      conversation_id: "e2e",
      mode: "RAG",
    }),
  ].join("");
}

function sseHeaders(extra: Record<string, string> = {}) {
  return {
    "content-type": "text/event-stream;charset=UTF-8",
    ...extra,
  };
}

type StoredChatMessage = {
  role: "user" | "assistant";
  content: string;
  citations?: typeof CITATION[];
  created_at?: string;
};

type ChatPayload = {
  message: string;
  locale?: string;
};

type ChatHistoryPayload = {
  messages: StoredChatMessage[];
};

async function mockHistory(
  page: Page,
  messages: StoredChatMessage[] = [],
  calls: ChatHistoryPayload[] = [],
) {
  await page.route(CHAT_HISTORY_PATTERN, async (route) => {
    const response = { messages };
    calls.push(response);
    await route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify(response),
    });
  });
}

async function mockChat(
  page: Page,
  calls: ChatPayload[] = [],
  history: StoredChatMessage[] = [],
) {
  await mockHistory(page, history);
  await page.route(CHAT_STREAM_PATTERN, async (route) => {
    calls.push(route.request().postDataJSON() as ChatPayload);
    await route.fulfill({
      status: 200,
      headers: sseHeaders(),
      body: sseAnswer(ANSWER),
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
    await mockHistory(page);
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
    await mockHistory(page);
    let release!: () => void;
    const gate = new Promise<void>((resolve) => {
      release = resolve;
    });
    await page.route(CHAT_STREAM_PATTERN, async (route) => {
      calls.push(route.request().postDataJSON() as ChatPayload);
      await gate;
      await route.fulfill({
        status: 200,
        headers: sseHeaders(),
        body: sseAnswer(ANSWER),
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
    expect(calls[0]).toEqual({ message: "Có việc Java remote không?", locale: "vi" });
    expect(calls[0]).not.toHaveProperty("history");
  });

  test("loads stored history from the server on mount without localStorage or JS cookie", async ({
    page,
  }) => {
    const historyCalls: ChatHistoryPayload[] = [];
    const stored: StoredChatMessage[] = [
      { role: "user", content: "Tìm Java" },
      { role: "assistant", content: ANSWER, citations: [CITATION] },
      { role: "user", content: "job đó yêu cầu gì?" },
      { role: "assistant", content: "Yêu cầu: 3 năm Java." },
    ];
    await mockHistory(page, stored, historyCalls);

    await page.goto("/vi");
    const dialog = await openChat(page);

    await expect(dialog.getByText("Tìm Java", { exact: true })).toBeVisible();
    await expect(dialog.getByText(ANSWER)).toBeVisible();
    await expect(dialog.getByText("Yêu cầu: 3 năm Java.")).toBeVisible();
    await expect(dialog.getByRole("link", { name: CITATION.title })).toBeVisible();
    expect(historyCalls).toHaveLength(1);

    expect(await page.evaluate(() => localStorage.getItem("rjp:chat:v1"))).toBeNull();
    const cookies = await page.context().cookies();
    expect(cookies.some((cookie) => cookie.name === "rjp_chat_session")).toBe(false);
  });

  test("does not send client history for follow-up questions", async ({ page }) => {
    const calls: ChatPayload[] = [];
    await mockHistory(page);
    await page.route(CHAT_STREAM_PATTERN, async (route) => {
      const payload = route.request().postDataJSON() as ChatPayload;
      calls.push(payload);
      const followUp = payload.message === "job đó yêu cầu gì?";
      await route.fulfill({
        status: 200,
        headers: sseHeaders(),
        body: sseAnswer(followUp ? "Yêu cầu: 3 năm Java." : ANSWER),
      });
    });

    await page.goto("/vi");
    const dialog = await openChat(page);
    await sendMessage(dialog, "Tìm Java");
    await expect(dialog.getByText(ANSWER)).toBeVisible();

    await sendMessage(dialog, "job đó yêu cầu gì?");
    await expect(dialog.getByText("Yêu cầu: 3 năm Java.")).toBeVisible();

    expect(calls).toHaveLength(2);
    expect(calls[1]).toEqual({ message: "job đó yêu cầu gì?", locale: "vi" });
    expect(calls[1]).not.toHaveProperty("history");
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

  test("persists history across refresh and tabs via DB cookie, clears when cookie is gone", async ({
    page,
    context,
  }) => {
    const sessionCookie = "11111111-1111-1111-1111-111111111111";
    let serverMessages: StoredChatMessage[] = [];
    let historyRequests = 0;
    let postRequests = 0;

    await context.route(CHAT_HISTORY_PATTERN, async (route) => {
      historyRequests += 1;
      const cookieHeader = route.request().headers()["cookie"] ?? "";
      const messages = cookieHeader.includes("rjp_chat_session=") ? serverMessages : [];
      await route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({ messages }),
      });
    });
    await context.route(CHAT_STREAM_PATTERN, async (route) => {
      postRequests += 1;
      const payload = route.request().postDataJSON() as ChatPayload;
      serverMessages = [
        ...serverMessages,
        { role: "user", content: payload.message },
        { role: "assistant", content: ANSWER, citations: [CITATION] },
      ];
      await route.fulfill({
        status: 200,
        headers: sseHeaders({
          "set-cookie": `rjp_chat_session=${sessionCookie}; HttpOnly; Path=/; SameSite=Lax`,
        }),
        body: sseAnswer(ANSWER),
      });
    });

    await page.goto("/vi");
    let dialog = await openChat(page);
    await sendMessage(dialog, "Tìm Java");
    await expect(dialog.getByText(ANSWER)).toBeVisible();

    expect(await page.evaluate(() => localStorage.getItem("rjp:chat:v1"))).toBeNull();
    const cookies = await context.cookies();
    const session = cookies.find((cookie) => cookie.name === "rjp_chat_session");
    expect(session?.value).toBe(sessionCookie);
    expect(session?.httpOnly).toBe(true);
    expect(serverMessages).toHaveLength(2);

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
    expect(await page.evaluate(() => localStorage.getItem("rjp:chat:v1"))).toBeNull();
    expect((await context.cookies()).some((cookie) => cookie.name === "rjp_chat_session")).toBe(false);
    expect(postRequests).toBe(1);
    expect(historyRequests).toBeGreaterThanOrEqual(3);
  });

  test("keeps the full conversation in UI without sending history payloads", async ({ page }) => {
    const calls: ChatPayload[] = [];
    await mockHistory(page);
    await page.route(CHAT_STREAM_PATTERN, async (route) => {
      const payload = route.request().postDataJSON() as ChatPayload;
      calls.push(payload);
      await route.fulfill({
        status: 200,
        headers: sseHeaders(),
        body: sseAnswer(`Trả lời cho ${payload.message}`, []),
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
    for (const call of calls) {
      expect(Object.keys(call).sort()).toEqual(["locale", "message"]);
    }
    await expect(dialog.getByText("Câu hỏi 1", { exact: true })).toBeVisible();
    await expect(dialog.getByText("Trả lời cho Câu hỏi 1", { exact: true })).toBeVisible();
    await expect(dialog.getByText("Câu hỏi 6", { exact: true })).toBeVisible();
    await expect(dialog.getByText("Trả lời cho Câu hỏi 6", { exact: true })).toBeVisible();
    expect(await page.evaluate(() => localStorage.getItem("rjp:chat:v1"))).toBeNull();
  });

  test("shows error, retries without duplicating the user message and badges unread replies", async ({
    page,
  }) => {
    await mockHistory(page);
    let attempts = 0;
    let release!: () => void;
    const gate = new Promise<void>((resolve) => {
      release = resolve;
    });
    await page.route(CHAT_STREAM_PATTERN, async (route) => {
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
        headers: sseHeaders(),
        body: sseAnswer(ANSWER),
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
    expect(calls[0]).toEqual({ message: "Find Java jobs", locale: "en" });
    await expect(dialog.getByRole("button", { name: "Minimize" })).toBeVisible();
  });

  test("replaces unsafe streamed delta with safe final answer", async ({ page }) => {
    await mockHistory(page);
    await page.route(CHAT_STREAM_PATTERN, async (route) => {
      const body = [
        sseEvent("meta", { conversation_id: "e2e" }),
        sseEvent("status", { stage: "thinking" }),
        sseEvent("delta", { text: "Công ty: Test Job\nLương: 1000 - 2000 USD" }),
        sseEvent("replace", { answer: ANSWER, reason: "raw_dump" }),
        sseEvent("done", {
          answer: ANSWER,
          citations: [CITATION],
          degraded: false,
          conversation_id: "e2e",
          mode: "RAG",
        }),
      ].join("");
      await route.fulfill({ status: 200, headers: sseHeaders(), body });
    });

    await page.goto("/vi");
    const dialog = await openChat(page);
    await sendMessage(dialog, "Tìm Java");
    await expect(dialog.getByText(ANSWER)).toBeVisible();
    await expect(dialog.getByText(/Công ty: Test Job/)).toHaveCount(0);
    await expect(dialog.getByRole("link", { name: CITATION.title })).toBeVisible();
  });

  test("renders bold, bullets and internal links from assistant answers safely", async ({ page }) => {
    await mockHistory(page);
    await page.route(CHAT_STREAM_PATTERN, async (route) => {
      await route.fulfill({
        status: 200,
        headers: sseHeaders(),
        body: sseAnswer(
          "**Ưu tiên**\n- [Java Developer](/jobs/java-developer-6)\n- <script>alert(1)</script>",
          [],
        ),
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
