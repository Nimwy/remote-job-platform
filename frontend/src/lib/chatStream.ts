export type SseParserHandlers = (event: string, data: string) => void;

/**
 * Parser SSE tối giản cho fetch ReadableStream (POST body nên không dùng EventSource).
 * Hỗ trợ event/data nhiều dòng, comment `:` (heartbeat) và chunk bị cắt giữa event.
 */
export function createSseParser(onEvent: SseParserHandlers) {
  let buffer = "";
  let eventName = "message";
  let dataLines: string[] = [];

  function dispatch() {
    if (dataLines.length > 0) {
      onEvent(eventName, dataLines.join("\n"));
    }
    eventName = "message";
    dataLines = [];
  }

  function processLine(line: string) {
    if (line === "") {
      dispatch();
      return;
    }
    if (line.startsWith(":")) {
      return;
    }
    const colon = line.indexOf(":");
    const field = colon === -1 ? line : line.slice(0, colon);
    let value = colon === -1 ? "" : line.slice(colon + 1);
    if (value.startsWith(" ")) {
      value = value.slice(1);
    }
    if (field === "event") {
      eventName = value || "message";
    } else if (field === "data") {
      dataLines.push(value);
    }
  }

  function consume() {
    let match = /\r\n|\n|\r/.exec(buffer);
    while (match && match.index !== undefined) {
      if (match[0] === "\r" && match.index === buffer.length - 1) {
        // Có thể chunk sau bắt đầu bằng \n của cặp \r\n.
        break;
      }
      const line = buffer.slice(0, match.index);
      buffer = buffer.slice(match.index + match[0].length);
      processLine(line);
      match = /\r\n|\n|\r/.exec(buffer);
    }
  }

  return {
    push(chunk: string) {
      if (!chunk) {
        return;
      }
      buffer += chunk;
      consume();
    },
    flush() {
      if (buffer.length > 0) {
        processLine(buffer);
        buffer = "";
      }
      dispatch();
    },
  };
}
