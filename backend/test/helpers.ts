import { vi } from "vitest";

export interface Upstream {
  status?: number;
  body: unknown;
  contentType?: string;
}

/** Stubs outbound fetch. [route] maps a request to a response; unmatched requests fail the test. */
export function mockFetch(route: (url: URL, init: RequestInit) => Upstream | unknown) {
  return vi.spyOn(globalThis, "fetch").mockImplementation(async (input, init = {}) => {
    const url = new URL(typeof input === "string" ? input : input instanceof URL ? input.href : input.url);
    const r = route(url, init as RequestInit);
    const res = (r && typeof r === "object" && "body" in (r as object) ? r : { body: r }) as Upstream;
    return new Response(typeof res.body === "string" ? res.body : JSON.stringify(res.body), {
      status: res.status ?? 200,
      headers: { "Content-Type": res.contentType ?? "application/json" },
    });
  });
}

export const testEnv = (overrides: Partial<Env> = {}) =>
  ({ APP_NAME: "Shelfie", TMDB_KEY: "test-tmdb-key", RAWG_KEY: "test-rawg-key", ...overrides }) as Env;
