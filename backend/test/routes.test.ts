import { env } from "cloudflare:test";
import { describe, expect, it } from "vitest";
import app from "../src/index";

describe("GET /v1/tokens/:provider", () => {
  it("is not implemented yet", async () => {
    const res = await app.request("/v1/tokens/tmdb", {}, env);
    expect(res.status).toBe(501);
    const body = (await res.json()) as { error: string; provider: string; brokered: boolean };
    expect(body).toMatchObject({ error: "not_implemented", provider: "tmdb", brokered: true });
  });

  it("rejects malformed provider ids", async () => {
    const res = await app.request("/v1/tokens/NOT%20OK", {}, env);
    expect(res.status).toBe(400);
  });

  it("no longer serves the old /v1/search stub", async () => {
    const res = await app.request("/v1/search?category=books&q=dune", {}, env);
    expect(res.status).toBe(404);
  });
});
