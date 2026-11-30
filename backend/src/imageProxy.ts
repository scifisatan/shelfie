/**
 * Image hosts that send no CORS headers. Native apps load them directly; the web app fetches images
 * with fetch() (Coil on wasm), which the browser blocks without CORS, so it goes through /v1/img.
 * Keep in sync with NO_CORS_IMAGE_HOSTS in the app (ui/platform/ImageProxy.kt).
 */
export const NO_CORS_IMAGE_HOSTS = ["media.kitsu.app", "media.kitsu.io"];

export const MAX_IMAGE_BYTES = 5 * 1024 * 1024;
const ONE_WEEK = 7 * 24 * 60 * 60;

export class ImageProxyError extends Error {
  constructor(readonly code: string, readonly status: 400 | 403 | 404 | 413 | 415 | 502) {
    super(code);
  }
}

/** Returns the allowed upstream URL for [raw], or throws. Only https URLs on [NO_CORS_IMAGE_HOSTS]. */
export function proxiedImageUrl(raw: string | undefined): URL {
  let url: URL;
  try {
    url = new URL(raw ?? "");
  } catch {
    throw new ImageProxyError("invalid_url", 400);
  }
  if (url.protocol !== "https:" || url.username || url.password || url.port) throw new ImageProxyError("invalid_url", 400);
  if (!NO_CORS_IMAGE_HOSTS.includes(url.hostname)) throw new ImageProxyError("host_not_allowed", 403);
  return url;
}

/** Fetches the image and returns it with CORS and long cache headers. Never stores anything but the edge cache. */
export async function fetchProxiedImage(url: URL, userAgent: string): Promise<Response> {
  let res: Response;
  try {
    res = await fetch(url.toString(), {
      headers: { "User-Agent": userAgent, Accept: "image/*" },
      redirect: "follow",
      signal: AbortSignal.timeout(10_000),
    });
  } catch {
    throw new ImageProxyError("upstream_unreachable", 502);
  }
  if (res.status === 404) throw new ImageProxyError("not_found", 404);
  if (!res.ok) throw new ImageProxyError("upstream_error", 502);
  const type = res.headers.get("Content-Type") ?? "";
  if (!type.startsWith("image/")) {
    await res.body?.cancel().catch(() => {});
    throw new ImageProxyError("unsupported_image", 415);
  }
  const length = Number(res.headers.get("Content-Length") ?? "0");
  if (length > MAX_IMAGE_BYTES) {
    await res.body?.cancel().catch(() => {});
    throw new ImageProxyError("too_large", 413);
  }
  return new Response(res.body, {
    headers: {
      "Content-Type": type,
      "Cache-Control": `public, max-age=${ONE_WEEK}, immutable`,
      "Access-Control-Allow-Origin": "*",
      "X-Content-Type-Options": "nosniff",
    },
  });
}
