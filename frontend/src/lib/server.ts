const JOB_API_URL = process.env.JOB_API_URL ?? "http://localhost:8080";

export async function serverFetch<T>(
  path: string,
  options?: { searchParams?: Record<string, string | number | undefined> },
): Promise<T | null> {
  const url = new URL(`${JOB_API_URL}/api${path}`);
  if (options?.searchParams) {
    for (const [key, value] of Object.entries(options.searchParams)) {
      if (value !== undefined && value !== "") {
        url.searchParams.set(key, String(value));
      }
    }
  }

  const res = await fetch(url.toString(), { cache: "no-store" });
  if (!res.ok) {
    return null;
  }
  return res.json();
}
