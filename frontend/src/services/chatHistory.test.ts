import { afterEach, describe, expect, it, vi } from "vitest";

import { deleteChatConversation, getChatConversation, listChatConversations } from "./chatHistory";

function ok(body: unknown) {
  return { ok: true, status: 200, json: () => Promise.resolve(body) };
}

afterEach(() => vi.unstubAllGlobals());

describe("chat history admin service", () => {
  it("listChatConversations builds query params including booleans", async () => {
    const fetchMock = vi.fn().mockResolvedValue(ok({ items: [] }));
    vi.stubGlobal("fetch", fetchMock);

    await listChatConversations({
      q: "Java",
      provider: "",
      mode: "TOOL",
      degraded: false,
      has_tools: true,
      from: "2026-12-01T00:00:00Z",
      page: 2,
      page_size: 10,
    });

    const [url] = fetchMock.mock.calls[0];
    expect(url).toContain("/api/admin/chat-conversations?");
    expect(url).toContain("q=Java");
    expect(url).toContain("mode=TOOL");
    expect(url).toContain("degraded=false");
    expect(url).toContain("has_tools=true");
    expect(url).toContain("from=2026-12-01T00%3A00%3A00Z");
    expect(url).not.toContain("provider=");
    expect(url).toContain("page=2");
    expect(url).toContain("page_size=10");
  });

  it("getChatConversation encodes id and calls detail endpoint", async () => {
    const fetchMock = vi.fn().mockResolvedValue(ok({ id: "abc", messages: [] }));
    vi.stubGlobal("fetch", fetchMock);

    await getChatConversation("abc");

    const [url] = fetchMock.mock.calls[0];
    expect(url).toBe("/api/admin/chat-conversations/abc");
  });

  it("deleteChatConversation sends DELETE", async () => {
    const fetchMock = vi.fn().mockResolvedValue({ ok: true, status: 204, json: () => Promise.resolve(null) });
    vi.stubGlobal("fetch", fetchMock);

    await deleteChatConversation("abc");

    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe("/api/admin/chat-conversations/abc");
    expect(init.method).toBe("DELETE");
  });
});
