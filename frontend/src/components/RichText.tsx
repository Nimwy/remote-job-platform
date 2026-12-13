/**
 * Render văn bản nhiều dòng: các dòng bắt đầu bằng "-", "•", "*" gộp thành <ul>,
 * các dòng còn lại thành <p>. Không render HTML thô để tránh XSS.
 */
export function RichText({ text }: { text: string }) {
  const lines = text.split("\n");
  const blocks: Array<{ type: "ul" | "p"; items: string[] }> = [];
  let currentList: string[] = [];

  const flushList = () => {
    if (currentList.length) {
      blocks.push({ type: "ul", items: currentList });
      currentList = [];
    }
  };

  for (const raw of lines) {
    const line = raw.trim();
    if (!line) {
      flushList();
      continue;
    }
    if (/^[-•*]\s*/.test(line)) {
      currentList.push(line.replace(/^[-•*]\s*/, ""));
    } else {
      flushList();
      blocks.push({ type: "p", items: [line] });
    }
  }
  flushList();

  return (
    <div className="text-slate-700">
      {blocks.map((block, index) =>
        block.type === "ul" ? (
          <ul key={index} className="mt-2 list-disc space-y-1 pl-5">
            {block.items.map((item, itemIndex) => (
              <li key={itemIndex}>{item}</li>
            ))}
          </ul>
        ) : (
          <p key={index} className={index > 0 ? "mt-2" : ""}>
            {block.items[0]}
          </p>
        ),
      )}
    </div>
  );
}
