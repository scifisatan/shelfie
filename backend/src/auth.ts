/**
 * Google sign-in and sessions, written against WebCrypto and D1 only (no auth library): RS256 ID-token
 * checks against Google's JWKS, opaque session tokens (only their SHA-256 is stored), and an
 * HMAC-signed cookie that carries the OAuth state and PKCE verifier between redirect and callback.
 */

export const GOOGLE_JWKS_URL = "https://www.googleapis.com/oauth2/v3/certs";
export const GOOGLE_AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth";
export const GOOGLE_TOKEN_URL = "https://oauth2.googleapis.com/token";
const GOOGLE_ISSUERS = ["accounts.google.com", "https://accounts.google.com"];

export const SESSION_COOKIE = "shelfie_session";
export const STATE_COOKIE = "shelfie_oauth";
export const SESSION_TTL_MS = 180 * 24 * 60 * 60 * 1000;
const LAST_SEEN_EVERY_MS = 24 * 60 * 60 * 1000;
const CLOCK_SKEW_S = 60;

export class AuthError extends Error {
  constructor(public readonly code: string, message = code) {
    super(message);
  }
}

// ---- encoding helpers ----

export function b64url(bytes: ArrayBuffer | Uint8Array): string {
  const arr = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
  let s = "";
  for (const b of arr) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

export function b64urlDecode(s: string): Uint8Array {
  const pad = s.length % 4 === 0 ? "" : "=".repeat(4 - (s.length % 4));
  const bin = atob(s.replace(/-/g, "+").replace(/_/g, "/") + pad);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

const enc = new TextEncoder();

export function randomToken(bytes = 32): string {
  return b64url(crypto.getRandomValues(new Uint8Array(bytes)));
}

export async function sha256Hex(s: string): Promise<string> {
  const d = new Uint8Array(await crypto.subtle.digest("SHA-256", enc.encode(s)));
  return [...d].map((b) => b.toString(16).padStart(2, "0")).join("");
}

export async function pkceChallenge(verifier: string): Promise<string> {
  return b64url(await crypto.subtle.digest("SHA-256", enc.encode(verifier)));
}

// ---- Google ID tokens ----

export interface GoogleClaims {
  sub: string;
  email?: string;
  email_verified?: boolean;
  name?: string;
  picture?: string;
  aud: string;
  iss: string;
  exp: number;
}

type Jwk = JsonWebKey & { kid?: string };
interface JwksCacheEntry { keys: Jwk[]; expiresAt: number }
let jwksCache: JwksCacheEntry | undefined;

/** For tests: forget the JWKS cached in this isolate. */
export function resetJwksCache() {
  jwksCache = undefined;
}

async function googleKeys(forceRefresh = false): Promise<Jwk[]> {
  const now = Date.now();
  if (!forceRefresh && jwksCache && jwksCache.expiresAt > now) return jwksCache.keys;
  const res = await fetch(GOOGLE_JWKS_URL);
  if (!res.ok) throw new AuthError("jwks_unavailable", `Google JWKS returned ${res.status}`);
  const body = (await res.json()) as { keys?: Jwk[] };
  const maxAge = Number(/max-age=(\d+)/.exec(res.headers.get("Cache-Control") ?? "")?.[1] ?? 3600);
  jwksCache = { keys: body.keys ?? [], expiresAt: now + Math.min(maxAge, 6 * 3600) * 1000 };
  return jwksCache.keys;
}

/**
 * Verifies a Google ID token: RS256 signature against Google's JWKS, issuer, expiry and audience. Per
 * Google's guidance the audience is the web client ID, also for tokens obtained on Android.
 */
export async function verifyGoogleIdToken(token: string, audiences: string[], nowMs = Date.now()): Promise<GoogleClaims> {
  const parts = token.split(".");
  if (parts.length !== 3) throw new AuthError("invalid_token", "Malformed token");
  let header: { alg?: string; kid?: string };
  let claims: GoogleClaims;
  try {
    header = JSON.parse(new TextDecoder().decode(b64urlDecode(parts[0]!)));
    claims = JSON.parse(new TextDecoder().decode(b64urlDecode(parts[1]!)));
  } catch {
    throw new AuthError("invalid_token", "Malformed token");
  }
  if (header.alg !== "RS256" || !header.kid) throw new AuthError("invalid_token", "Unsupported token algorithm");

  let jwk = (await googleKeys()).find((k) => k.kid === header.kid);
  if (!jwk) jwk = (await googleKeys(true)).find((k) => k.kid === header.kid); // keys rotate
  if (!jwk) throw new AuthError("invalid_token", "Unknown signing key");

  const key = await crypto.subtle.importKey(
    "jwk",
    { kty: jwk.kty, n: jwk.n, e: jwk.e, alg: "RS256", ext: true },
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["verify"],
  );
  const ok = await crypto.subtle.verify(
    "RSASSA-PKCS1-v1_5", key, b64urlDecode(parts[2]!), enc.encode(`${parts[0]}.${parts[1]}`),
  );
  if (!ok) throw new AuthError("invalid_token", "Bad signature");

  const nowS = Math.floor(nowMs / 1000);
  if (!GOOGLE_ISSUERS.includes(claims.iss)) throw new AuthError("invalid_token", "Wrong issuer");
  if (typeof claims.exp !== "number" || claims.exp + CLOCK_SKEW_S < nowS) throw new AuthError("invalid_token", "Token expired");
  const aud = Array.isArray(claims.aud) ? claims.aud : [claims.aud];
  if (!aud.some((a) => audiences.includes(a))) throw new AuthError("invalid_token", "Wrong audience");
  if (!claims.sub) throw new AuthError("invalid_token", "No subject");
  return claims;
}

// ---- users and sessions ----

export interface User {
  id: string;
  email: string | null;
  name: string | null;
  pictureUrl: string | null;
}

interface UserRow { id: string; email: string | null; name: string | null; picture_url: string | null }
const toUser = (r: UserRow): User => ({ id: r.id, email: r.email, name: r.name, pictureUrl: r.picture_url });

/** Finds or creates the user for a Google subject, refreshing name, email and picture. */
export async function upsertUser(
  db: D1Database,
  sub: string,
  profile: { email?: string | null; name?: string | null; picture?: string | null },
  now = Date.now(),
): Promise<User> {
  const row = await db
    .prepare(
      `INSERT INTO app_user (id, google_sub, email, name, picture_url, created_at, updated_at)
       VALUES (?, ?, ?, ?, ?, ?, ?)
       ON CONFLICT(google_sub) DO UPDATE SET email = excluded.email, name = excluded.name,
         picture_url = excluded.picture_url, updated_at = excluded.updated_at
       RETURNING id, email, name, picture_url`,
    )
    .bind(crypto.randomUUID(), sub, profile.email ?? null, profile.name ?? null, profile.picture ?? null, now, now)
    .first<UserRow>();
  return toUser(row!);
}

export async function createSession(db: D1Database, userId: string, now = Date.now()): Promise<string> {
  const token = randomToken();
  await db
    .prepare("INSERT INTO auth_session (token_hash, user_id, created_at, expires_at, last_seen_at) VALUES (?, ?, ?, ?, ?)")
    .bind(await sha256Hex(token), userId, now, now + SESSION_TTL_MS, now)
    .run();
  return token;
}

/** The session's user, or null if the token is unknown or expired. Touches last_seen at most daily. */
export async function sessionUser(db: D1Database, token: string, waitUntil?: (p: Promise<unknown>) => void, now = Date.now()): Promise<User | null> {
  const hash = await sha256Hex(token);
  const row = await db
    .prepare(
      `SELECT u.id, u.email, u.name, u.picture_url, s.expires_at, s.last_seen_at
       FROM auth_session s JOIN app_user u ON u.id = s.user_id WHERE s.token_hash = ?`,
    )
    .bind(hash)
    .first<UserRow & { expires_at: number; last_seen_at: number }>();
  if (!row || row.expires_at <= now) return null;
  if (now - row.last_seen_at > LAST_SEEN_EVERY_MS) {
    const p = db.prepare("UPDATE auth_session SET last_seen_at = ? WHERE token_hash = ?").bind(now, hash).run();
    if (waitUntil) waitUntil(p); else await p;
  }
  return toUser(row);
}

export async function deleteSession(db: D1Database, token: string): Promise<void> {
  await db.prepare("DELETE FROM auth_session WHERE token_hash = ?").bind(await sha256Hex(token)).run();
}

// ---- signed OAuth state cookie ----

async function hmacKey(secret: string) {
  return crypto.subtle.importKey("raw", enc.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign", "verify"]);
}

export interface OAuthState { state: string; verifier: string; returnTo: string; exp: number }

export async function signState(secret: string, value: OAuthState): Promise<string> {
  const body = b64url(enc.encode(JSON.stringify(value)));
  const sig = b64url(await crypto.subtle.sign("HMAC", await hmacKey(secret), enc.encode(body)));
  return `${body}.${sig}`;
}

export async function readState(secret: string, cookie: string | undefined, nowMs = Date.now()): Promise<OAuthState | null> {
  if (!cookie) return null;
  const [body, sig] = cookie.split(".");
  if (!body || !sig) return null;
  const ok = await crypto.subtle.verify("HMAC", await hmacKey(secret), b64urlDecode(sig), enc.encode(body));
  if (!ok) return null;
  try {
    const v = JSON.parse(new TextDecoder().decode(b64urlDecode(body))) as OAuthState;
    return v.exp > nowMs ? v : null;
  } catch {
    return null;
  }
}

/** Only same-site paths are allowed as the post-sign-in destination. */
export function safeReturnTo(value: string | undefined): string {
  return value && value.startsWith("/") && !value.startsWith("//") ? value : "/";
}
