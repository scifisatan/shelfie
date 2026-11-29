import type { Context } from "hono";

/**
 * Web-only CORS pass-through for metadata providers whose APIs send no CORS headers.
 * Narrow on purpose: only providers listed here, only GET, only that provider's host (no redirects
 * followed elsewhere), and successful responses are cached briefly with the Cache API
 * (a Workers Free plan feature). Android and iOS always call providers directly.
 *
 * Currently only RAWG needs it. The provider's app key travels in the query string exactly as the
 * native apps send it; the Worker holds no secrets for this route.
 */
export const PROXY_HOSTS: Record<string, string> = {
  rawg: "api.rawg.io",
};

export const PROXY_CACHE_SECONDS = 600;

const MAX_PATH = 512;

export async function proxyProvider(c: Context<{ Bindings: Env }>): Promise<Response> {
  const provider = c.req.param("provider") ?? "";
  const host = PROXY_HOSTS[provider];
  if (!host) return c.json({ error: "unknown_provider" }, 404);
  if (c.req.method !== "GET") return c.json({ error: "method_not_allowed" }, 405, { Allow: "GET" });

  const incoming = new URL(c.req.url);
  const prefix = `/v1/proxy/${provider}`;
  const rest = incoming.pathname.slice(prefix.length);
  if (!rest.startsWith("/") || rest.length > MAX_PATH || rest.includes("..") || rest.includes("//") || rest.includes("\\")) {
    return c.json({ error: "invalid_path" }, 400);
  }
  const upstream = new URL(`https://${host}${rest}${incoming.search}`);
  if (upstream.hostname !== host || upstream.protocol !== "https:") {
    return c.json({ error: "invalid_path" }, 400);
  }

  // caches.default is a no-op on workers.dev subdomains and in some local setups; treat it as optional.
  const cache = typeof caches !== "undefined" ? caches.default : undefined;
  const cacheKey = new Request(upstream.toString(), { method: "GET" });
  const cached = await cache?.match(cacheKey).catch(() => undefined);
  if (cached) return withCors(cached, "HIT");

  let res: Response;
  try {
    res = await fetch(upstream.toString(), {
      method: "GET",
      redirect: "manual",
      headers: { Accept: "application/json", "User-Agent": c.env.APP_NAME },
    });
  } catch {
    return c.json({ error: "upstream_unreachable" }, 502);
  }
  if (res.status >= 300 && res.status < 400) return c.json({ error: "upstream_redirect" }, 502);

  const headers = new Headers();
  headers.set("Content-Type", res.headers.get("Content-Type") ?? "application/json");
  headers.set("Cache-Control", res.ok ? `public, max-age=${PROXY_CACHE_SECONDS}` : "no-store");
  const out = new Response(res.body, { status: res.status, headers });
  if (res.ok && cache) {
    c.executionCtx.waitUntil(cache.put(cacheKey, out.clone()).catch(() => undefined));
  }
  return withCors(out, "MISS");
}

function withCors(res: Response, cacheStatus: string): Response {
  const out = new Response(res.body, res);
  out.headers.set("Access-Control-Allow-Origin", "*");
  out.headers.set("X-Proxy-Cache", cacheStatus);
  return out;
}
