import { afterEach, describe, expect, it, vi } from "vitest";

import { ApiError } from "../lib/api";
import { streamChat } from "./chat";

function sseResponse(chunks: string[], status = 200) {
  const encoder = new TextEncoder();
  const body = new ReadableStream<Uint8Array>({
    start(controller) {
      for (const chunk of chunks) {
        controller.enqueue(encoder.encode(chunk));
      }
      controller.close();
    },
  });
  return new Response(body, {
    status,
    headers: { "Content-Type": "text/event-stream;charset=UTF-8" },
  });
}

afterEach(() => vi.unstubAllGlobals());

describe("streamChat service", () => {
  it("reads SSE chunks and dispatches status, delta, replace, done", async () => {
    const fetchMock = vi.fn().mockResolvedValue(
      sseResponse([
        "event: meta\ndata: {\"conversation_id\":\"c1\"}\n\n",
        "event: status\ndata: {\"stage\":\"thinking\"}\n\n",
        "event: delta\ndata: {\"text\":\"Công ty: Test\"}\n\n",
        "event: replace\ndata: {\"answer\":\"Tin phù hợp\",\"reason\":\"raw_dump\"}\n\n",
        "event: done\ndata: {\"answer\":\"Tin phù hợp\",\"citations\":[{\"id\":7,\"title\":\"Test Job\",\"url\":\"/jobs/test-job-7\"}],\"degraded\":false,\"conversation_id\":\"c1\",\"mode\":\"RAG\"}\n\n",
      ]),
    );
    vi.stubGlobal("fetch", fetchMock);
    const events: string[] = [];
    let doneAnswer = "";

    await streamChat({ message: "Tìm Java", locale: "vi" }, {
      onMeta: (payload) => events.push(`meta:${payload.conversation_id}`),
      onStatus: (payload) => events.push(`status:${payload.stage}`),
      onDelta: (payload) => events.push(`delta:${payload.text}`),
      onReplace: (payload) => events.push(`replace:${payload.reason}:${payload.answer}`),
      onDone: (payload) => {
        doneAnswer = payload.answer;
        events.push(`done:${payload.citations.length}:${payload.mode}`);
      },
    });

    expect(events).toEqual([
      "meta:c1",
      "status:thinking",
      "delta:Công ty: Test",
      "replace:raw_dump:Tin phù hợp",
      "done:1:RAG",
    ]);
    expect(doneAnswer).toBe("Tin phù hợp");
    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe("/api/chat/stream");
    expect(init.method).toBe("POST");
    expect(init.headers).toMatchObject({
      "Content-Type": "application/json",
      Accept: "text/event-stream, application/json",
    });
  });

  it("maps non-OK JSON errors to ApiError and throws on stream error event", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(
        new Response(
          JSON.stringify({ error: { code: "rate_limit_exceeded", message: "too fast" } }),
          { status: 429, headers: { "Content-Type": "application/json" } },
        ),
      ),
    );
    await expect(streamChat({ message: "hi" }, {})).rejects.toMatchObject({
      name: "ApiError",
      code: "rate_limit_exceeded",
    });

    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(
        sseResponse([
          "event: error\ndata: {\"code\":\"chat_error\",\"message\":\"failed\",\"retryable\":true}\n\n",
        ]),
      ),
    );
    await expect(streamChat({ message: "hi" }, {})).rejects.toBeInstanceOf(ApiError);
  });
});
