import { plainText } from "./text";

/**
 * Link previews for links shared into the app: page title, description, image (Open Graph / <title>),
 * and, for pages of a provider we already support, which catalog item it is so the app can resolve it
 * through `/v1/items`. Only the preview metadata is returned; images stay provider/site URLs.
 *
 * SSRF guards: http(s) only, default ports only, no IP literals (so no private or loopback addresses)
 * and no local-looking host names, at most 3 redirects (each re-checked), 5 s timeout, 512 KB read.
 * Workers fetch from Cloudflare's network and can't reach private networks behind a public name.
 */

export interface LinkPreview {
  url: string;
  title?: string;
  description?: string;
  imageUrl?: string;
  siteName?: string;
  match?: { source: string; externalId: string; category: string };
}

export class PreviewError extends Error {
  constructor(public readonly code: string, public readonly status: 400 | 422 | 502) {
    super(code);
  }
}

const MAX_BYTES = 512 * 1024;
const MAX_REDIRECTS = 3;

/** Throws PreviewError("blocked_url") for anything that isn't a public http(s) host on a default port. */
export function checkUrl(raw: string): URL {
  let url: URL;
  try {
    url = new URL(raw);
  } catch {
    throw new PreviewError("invalid_url", 400);
  }
  const host = url.hostname.toLowerCase().replace(/\.$/, "");
  const blocked =
    !["http:", "https:"].includes(url.protocol) ||
    url.username !== "" || url.password !== "" ||
    (url.port !== "" && url.port !== "80" && url.port !== "443") ||
    !host.includes(".") ||
    /^[\d.]+$/.test(host) || // IPv4 literal (incl. shorthand like 127.1)
    host.startsWith("[") || host.includes(":") || // IPv6 literal
    /^0x/i.test(host) ||
    /(^|\.)(localhost|local|internal|intranet|lan|home|corp|localdomain|home\.arpa)$/.test(host);
  if (blocked) throw new PreviewError("blocked_url", 400);
  return url;
}

/** Provider pages we can resolve to a catalog item. */
export function matchProvider(url: URL): LinkPreview["match"] {
  const host = url.hostname.replace(/^www\./, "");
  const path = url.pathname;
  let m: RegExpMatchArray | null;
  if (host === "themoviedb.org" && (m = path.match(/^\/(movie|tv)\/(\d+)/)))
    return { source: "tmdb", externalId: m[2]!, category: m[1] === "tv" ? "tv" : "movies" };
  if (host === "openlibrary.org" && (m = path.match(/^\/works\/(OL\d+W)/))) return { source: "openlibrary", externalId: m[1]!, category: "books" };
  if (host === "rawg.io" && (m = path.match(/^\/games\/([\w-]+)/))) return { source: "rawg", externalId: m[1]!, category: "games" };
  if (host === "anilist.co" && (m = path.match(/^\/(anime|manga)\/(\d+)/))) return { source: "anilist", externalId: m[2]!, category: m[1]! };
  if (host === "tvmaze.com" && (m = path.match(/^\/shows\/(\d+)/))) return { source: "tvmaze", externalId: m[1]!, category: "tv" };
  if (host === "music.apple.com" && (m = path.match(/\/album\/(?:[^/]+\/)?(\d+)/))) return { source: "itunes", externalId: m[1]!, category: "albums" };
  if (host === "podcasts.apple.com" && (m = path.match(/\/id(\d+)/))) return { source: "itunes", externalId: m[1]!, category: "podcasts" };
  return undefined;
}

function decodeEntities(s: string): string {
  return s
    .replace(/&#(\d+);/g, (_, n) => String.fromCodePoint(Number(n)))
    .replace(/&#x([0-9a-f]+);/gi, (_, n) => String.fromCodePoint(parseInt(n, 16)))
    .replace(/&quot;/g, '"').replace(/&#39;|&apos;/g, "'").replace(/&lt;/g, "<").replace(/&gt;/g, ">").replace(/&amp;/g, "&");
}

/** Reads <meta property/name="..." content="..."> in either attribute order, and <title>. */
export function parseHtml(html: string, base: URL): Omit<LinkPreview, "url" | "match"> {
  const head = html.slice(0, MAX_BYTES);
  const meta = (key: string) => {
    for (const tag of head.match(/<meta\s[^>]*>/gi) ?? []) {
      const name = /(?:property|name)\s*=\s*["']([^"']+)["']/i.exec(tag)?.[1]?.toLowerCase();
      if (name === key) {
        const content = /content\s*=\s*["']([^"']*)["']/i.exec(tag)?.[1];
        if (content) return decodeEntities(content).trim() || undefined;
      }
    }
    return undefined;
  };
  const title = meta("og:title") ?? meta("twitter:title") ?? (/<title[^>]*>([^<]*)<\/title>/i.exec(head)?.[1]?.trim() || undefined);
  const image = meta("og:image") ?? meta("og:image:url") ?? meta("twitter:image");
  let imageUrl: string | undefined;
  if (image) {
    try {
      const resolved = new URL(image, base);
      if (resolved.protocol === "https:" || resolved.protocol === "http:") imageUrl = resolved.href;
    } catch { /* ignore bad image URLs */ }
  }
  return {
    title: title ? decodeEntities(title).slice(0, 300) : undefined,
    description: plainText(meta("og:description") ?? meta("description"))?.slice(0, 500),
    imageUrl,
    siteName: meta("og:site_name")?.slice(0, 100),
  };
}

async function readLimited(res: Response): Promise<string> {
  const reader = res.body?.getReader();
  if (!reader) return "";
  const chunks: Uint8Array[] = [];
  let size = 0;
  while (size < MAX_BYTES) {
    const { done, value } = await reader.read();
    if (done) break;
    chunks.push(value);
    size += value.byteLength;
  }
  await reader.cancel().catch(() => {});
  const all = new Uint8Array(Math.min(size, MAX_BYTES));
  let offset = 0;
  for (const c of chunks) {
    const part = c.subarray(0, all.length - offset);
    all.set(part, offset);
    offset += part.length;
    if (offset >= all.length) break;
  }
  return new TextDecoder().decode(all);
}

export async function fetchPreview(raw: string, userAgent: string): Promise<LinkPreview> {
  let url = checkUrl(raw);
  const match = matchProvider(url);
  for (let hop = 0; ; hop++) {
    let res: Response;
    try {
      res = await fetch(url.href, {
        redirect: "manual",
        headers: { "User-Agent": `${userAgent} link preview`, Accept: "text/html,application/xhtml+xml;q=0.9,*/*;q=0.5" },
        signal: AbortSignal.timeout(5000),
      });
    } catch {
      throw new PreviewError("fetch_failed", 502);
    }
    if (res.status >= 300 && res.status < 400 && res.headers.get("Location")) {
      await res.body?.cancel();
      if (hop >= MAX_REDIRECTS) throw new PreviewError("too_many_redirects", 502);
      url = checkUrl(new URL(res.headers.get("Location")!, url).href);
      continue;
    }
    if (!res.ok) {
      await res.body?.cancel();
      // Still useful: the app can save the bare link (and a provider match).
      return { url: url.href, match: match ?? matchProvider(url) };
    }
    const type = res.headers.get("Content-Type") ?? "";
    if (type.startsWith("image/")) {
      await res.body?.cancel();
      return { url: url.href, imageUrl: url.href, match };
    }
    if (!type.includes("html")) {
      await res.body?.cancel();
      return { url: url.href, match };
    }
    const parsed = parseHtml(await readLimited(res), url);
    return { url: url.href, ...parsed, match: match ?? matchProvider(url) };
  }
}
