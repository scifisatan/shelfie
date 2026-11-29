import { createExecutionContext, env, waitOnExecutionContext } from "cloudflare:test";
import { afterEach, describe, expect, it, vi } from "vitest";
import app from "../src/index";

function stubUpstream(body: unknown = { results: [] }, init: ResponseInit = { status: 200 }) {
  return vi.spyOn(globalThis, "fetch").mockImplementation(async () =>
    new Response(JSON.stringify(body), { ...init, headers: { "Content-Type": "application/json" } }),
  );
}

async function call(path: string, init: RequestInit = {}) {
  const ctx = createExecutionContext();
  const res = await app.fetch(new Request(`http://localhost${path}`, init), env, ctx);
  await waitOnExecutionContext(ctx);
  return res;
}

afterEach(() => vi.restoreAllMocks());

describe("/v1/proxy/:provider/*", () => {
  it("forwards GETs to the allowlisted host only, with CORS and cache headers", async () => {
    const upstream = stubUpstream({ results: [{ id: 1, name: "Hades" }] });
    const res = await call("/v1/proxy/rawg/api/games?search=hades-proxy-test&key=test", {
      headers: { Origin: "http://localhost:8080" },
    });
    expect(res.status).toBe(200);
    expect(res.headers.get("Access-Control-Allow-Origin")).toBe("*");
    expect(res.headers.get("Cache-Control")).toBe("public, max-age=600");
    expect(await res.json()).toEqual({ results: [{ id: 1, name: "Hades" }] });
    expect(upstream).toHaveBeenCalledTimes(1);
    const [url, init] = upstream.mock.calls[0] as [string, RequestInit];
    expect(url).toBe("https://api.rawg.io/api/games?search=hades-proxy-test&key=test");
    expect(init.method).toBe("GET");
    expect(init.redirect).toBe("manual");
    expect(new Headers(init.headers).get("User-Agent")).toBe("Shelfie");
  });

  it("rejects providers that are not allowlisted", async () => {
    const upstream = stubUpstream();
    for (const provider of ["tmdb", "openlibrary", "evil"]) {
      const res = await call(`/v1/proxy/${provider}/anything`);
      expect(res.status).toBe(404);
    }
    expect(upstream).not.toHaveBeenCalled();
  });

  it("only allows GET", async () => {
    const upstream = stubUpstream();
    const res = await call("/v1/proxy/rawg/api/games", { method: "POST", body: "{}" });
    expect(res.status).toBe(405);
    expect(upstream).not.toHaveBeenCalled();
  });

  it("refuses paths that could escape the provider host", async () => {
    const upstream = stubUpstream();
    for (const path of ["/v1/proxy/rawg//evil.example/x", "/v1/proxy/rawg/%2e%2e/x", "/v1/proxy/rawg@evil.example/x"]) {
      const res = await call(path);
      expect([400, 404]).toContain(res.status);
    }
    expect(upstream).not.toHaveBeenCalled();
    // URL parsing turns a backslash into a slash before the Worker sees it: still the same host.
    await call("/v1/proxy/rawg/api\\games");
    expect((upstream.mock.calls[0] as [string])[0]).toBe("https://api.rawg.io/api/games");
  });

  it("does not follow upstream redirects or cache errors", async () => {
    stubUpstream({}, { status: 302, headers: { Location: "https://elsewhere.example/" } });
    expect((await call("/v1/proxy/rawg/api/games?search=redirect-test")).status).toBe(502);
    vi.restoreAllMocks();
    stubUpstream({ error: "The key parameter is not provided" }, { status: 401 });
    const res = await call("/v1/proxy/rawg/api/games?search=nokey-test");
    expect(res.status).toBe(401);
    expect(res.headers.get("Cache-Control")).toBe("no-store");
    expect(res.headers.get("Access-Control-Allow-Origin")).toBe("*");
  });
});
