import { createExecutionContext, env, waitOnExecutionContext } from "cloudflare:test";
import { afterEach, beforeAll, beforeEach, describe, expect, it, vi } from "vitest";
import { b64url, readState, resetJwksCache, signState, verifyGoogleIdToken } from "../src/auth";
import app from "../src/index";

const AUD = "test-web-client.apps.googleusercontent.com";
let keys: CryptoKeyPair;
let jwk: JsonWebKey;

beforeAll(async () => {
  keys = (await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true, ["sign", "verify"],
  )) as CryptoKeyPair;
  jwk = (await crypto.subtle.exportKey("jwk", keys.publicKey)) as JsonWebKey;
});

const enc = new TextEncoder();
async function idToken(claims: Record<string, unknown>, kid = "k1", signer = keys.privateKey) {
  const head = b64url(enc.encode(JSON.stringify({ alg: "RS256", kid, typ: "JWT" })));
  const body = b64url(enc.encode(JSON.stringify({
    iss: "https://accounts.google.com", aud: AUD, sub: "google-123", email: "ada@example.com", name: "Ada",
    exp: Math.floor(Date.now() / 1000) + 3600, ...claims,
  })));
  const sig = b64url(await crypto.subtle.sign("RSASSA-PKCS1-v1_5", signer, enc.encode(`${head}.${body}`)));
  return `${head}.${body}.${sig}`;
}

/** Google's JWKS endpoint, mocked. Counts calls so caching can be checked. */
function mockJwks() {
  return vi.spyOn(globalThis, "fetch").mockImplementation(async (input) => {
    const url = typeof input === "string" ? input : input instanceof URL ? input.href : input.url;
    if (url.startsWith("https://www.googleapis.com/oauth2/v3/certs")) {
      return new Response(JSON.stringify({ keys: [{ ...jwk, kid: "k1", alg: "RS256", use: "sig" }] }), {
        headers: { "Content-Type": "application/json", "Cache-Control": "public, max-age=3600" },
      });
    }
    throw new Error(`unexpected fetch ${url}`);
  });
}

async function call(method: string, path: string, init: { body?: unknown; token?: string; cookie?: string; env?: Partial<Env> } = {}) {
  const headers: Record<string, string> = {};
  if (init.body !== undefined) headers["Content-Type"] = "application/json";
  if (init.token) headers.Authorization = `Bearer ${init.token}`;
  if (init.cookie) headers.Cookie = init.cookie;
  const ctx = createExecutionContext();
  const res = await app.fetch(
    new Request(`http://localhost${path}`, { method, headers, body: init.body === undefined ? undefined : JSON.stringify(init.body), redirect: "manual" }),
    { ...env, ...init.env },
    ctx,
  );
  await waitOnExecutionContext(ctx);
  return res;
}

beforeEach(async () => {
  resetJwksCache();
  await env.DB.batch([env.DB.prepare("DELETE FROM auth_session"), env.DB.prepare("DELETE FROM app_user")]);
});
afterEach(() => vi.restoreAllMocks());

describe("Google ID token verification", () => {
  it("accepts a valid token and caches the JWKS", async () => {
    const fetch = mockJwks();
    const claims = await verifyGoogleIdToken(await idToken({}), [AUD]);
    expect(claims).toMatchObject({ sub: "google-123", email: "ada@example.com" });
    await verifyGoogleIdToken(await idToken({ sub: "other" }), [AUD]);
    expect(fetch).toHaveBeenCalledTimes(1);
  });

  it("rejects wrong audience, issuer, expiry, key and signature", async () => {
    mockJwks();
    await expect(verifyGoogleIdToken(await idToken({ aud: "someone-else" }), [AUD])).rejects.toThrow("Wrong audience");
    await expect(verifyGoogleIdToken(await idToken({ iss: "https://evil.example" }), [AUD])).rejects.toThrow("Wrong issuer");
    await expect(verifyGoogleIdToken(await idToken({ exp: Math.floor(Date.now() / 1000) - 3600 }), [AUD])).rejects.toThrow("expired");
    await expect(verifyGoogleIdToken(await idToken({}, "unknown-kid"), [AUD])).rejects.toThrow("Unknown signing key");
    const other = (await crypto.subtle.generateKey(
      { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" }, true, ["sign"],
    )) as CryptoKeyPair;
    await expect(verifyGoogleIdToken(await idToken({}, "k1", other.privateKey), [AUD])).rejects.toThrow("Bad signature");
    await expect(verifyGoogleIdToken("not.a-token", [AUD])).rejects.toThrow();
  });

  it("signs the OAuth state cookie and rejects tampering", async () => {
    const value = { state: "s", verifier: "v", returnTo: "/", exp: Date.now() + 60_000 };
    const cookie = await signState("secret", value);
    expect(await readState("secret", cookie)).toEqual(value);
    expect(await readState("other-secret", cookie)).toBeNull();
    expect(await readState("secret", cookie.replace(/^./, "x"))).toBeNull();
    expect(await readState("secret", await signState("secret", { ...value, exp: Date.now() - 1 }))).toBeNull();
  });
});

describe("auth routes", () => {
  it("exchanges an Android ID token for a session, then signs out", async () => {
    mockJwks();
    const res = await call("POST", "/v1/auth/google/token", { body: { idToken: await idToken({}) } });
    expect(res.status).toBe(200);
    const { token, user } = (await res.json()) as { token: string; user: { id: string; email: string } };
    expect(user.email).toBe("ada@example.com");
    // Only the hash is stored.
    const stored = await env.DB.prepare("SELECT token_hash FROM auth_session").first<{ token_hash: string }>();
    expect(stored!.token_hash).not.toBe(token);

    expect(((await (await call("GET", "/v1/me", { token })).json()) as { user: { id: string } }).user.id).toBe(user.id);
    // Same Google account again: same user.
    const again = (await (await call("POST", "/v1/auth/google/token", { body: { idToken: await idToken({ name: "Ada L." }) } })).json()) as { user: { id: string; name: string } };
    expect(again.user).toMatchObject({ id: user.id, name: "Ada L." });

    expect((await call("POST", "/v1/auth/signout", { token, body: {} })).status).toBe(200);
    expect((await call("GET", "/v1/me", { token })).status).toBe(401);
  });

  it("rejects bad tokens and unauthenticated calls", async () => {
    mockJwks();
    expect((await call("POST", "/v1/auth/google/token", { body: { idToken: await idToken({ aud: "x" }) } })).status).toBe(401);
    expect((await call("POST", "/v1/auth/google/token", { body: {} })).status).toBe(400);
    expect((await call("GET", "/v1/me")).status).toBe(401);
    expect((await call("GET", "/v1/me", { token: "made-up" })).status).toBe(401);
    expect((await call("POST", "/v1/sync", { body: {} })).status).toBe(401);
  });

  it("degrades when Google isn't configured", async () => {
    const off = { GOOGLE_WEB_CLIENT_ID: "", GOOGLE_WEB_CLIENT_SECRET: "" };
    expect(await (await call("GET", "/v1/auth/config", { env: off })).json()).toEqual({ googleWeb: false, googleToken: false, dev: false });
    expect((await call("GET", "/v1/auth/google/start", { env: off })).status).toBe(503);
    expect((await call("POST", "/v1/auth/google/token", { body: { idToken: "x".repeat(30) }, env: off })).status).toBe(503);
  });

  it("starts the web OAuth flow with PKCE and a signed state cookie", async () => {
    const res = await call("GET", "/v1/auth/google/start?returnTo=/settings");
    expect(res.status).toBe(302);
    const loc = new URL(res.headers.get("Location")!);
    expect(loc.origin).toBe("https://accounts.google.com");
    expect(loc.searchParams.get("client_id")).toBe(AUD);
    expect(loc.searchParams.get("redirect_uri")).toBe("http://localhost/v1/auth/callback/google");
    expect(loc.searchParams.get("code_challenge_method")).toBe("S256");
    expect(res.headers.get("Set-Cookie")).toMatch(/shelfie_oauth=.+HttpOnly/);
    // A callback without the cookie is refused.
    const cb = await call("GET", `/v1/auth/callback/google?code=c&state=${loc.searchParams.get("state")}`);
    expect(cb.headers.get("Location")).toBe("/?signin=invalid_state");
  });

  it("offers the fake sign-in only when ENVIRONMENT=dev", async () => {
    const body = { email: "dev@example.com", name: "Dev" };
    expect((await call("POST", "/v1/auth/dev", { body })).status).toBe(404);
    const res = await call("POST", "/v1/auth/dev", { body, env: { ENVIRONMENT: "dev" } });
    expect(res.status).toBe(200);
    const cookie = res.headers.get("Set-Cookie")!.split(";")[0]!;
    expect(cookie).toMatch(/^shelfie_session=/);
    expect((await call("GET", "/v1/me", { cookie })).status).toBe(200);
  });
});
