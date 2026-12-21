import { describe, expect, it } from "vitest";

import { createSseParser } from "./chatStream";

describe("createSseParser", () => {
  it("parses events split across chunks and ignores comments", () => {
    const events: Array<[string, string]> = [];
    const parser = createSseParser((event, data) => events.push([event, data]));

    parser.push(": ping\n\nevent: status\ndata: {\"stage\":\"retr");
    parser.push("ieving\"}\n\nevent: delta\ndata: {\"text\":\"Xin \"}\n\n");
    parser.push("event: done\r\ndata: {\"answer\":\"Xin chào\"}\r\n\r\n");
    parser.flush();

    expect(events).toEqual([
      ["status", "{\"stage\":\"retrieving\"}"],
      ["delta", "{\"text\":\"Xin \"}"],
      ["done", "{\"answer\":\"Xin chào\"}"],
    ]);
  });

  it("joins multiline data and preserves state for partial CRLF", () => {
    const events: Array<[string, string]> = [];
    const parser = createSseParser((event, data) => events.push([event, data]));

    parser.push("event: replace\r");
    parser.push("\ndata: line1\ndata: line2\n");
    parser.push("\n");
    parser.flush();

    expect(events).toEqual([["replace", "line1\nline2"]]);
  });
});
