import { env } from "cloudflare:test";
import { describe, expect, it } from "vitest";
import app from "../src/index";

describe("GET /health", () => {
  it("reports ok with the app name", async () => {
    const res = await app.request("/health", {}, env);
    expect(res.status).toBe(200);
    const body = (await res.json()) as { status: string; app: string };
    expect(body.status).toBe("ok");
    expect(body.app).toBe("Shelfie");
  });
});
