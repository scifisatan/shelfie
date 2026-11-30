import type { CatalogItem } from "../schema";
import { compact, nonBlank, plainText, yearOf } from "../text";
import { largeArtwork } from "./itunes";
import type { Provider } from "./types";

const ORIGIN = "https://itunes.apple.com";
const PAGE = 20;

interface AbResult {
  kind?: string; trackId?: number; trackName?: string; artistName?: string; releaseDate?: string;
  trackViewUrl?: string; artworkUrl100?: string; genres?: string[]; description?: string;
}

/** Store categories that say nothing about the book itself. */
const GENERIC = new Set(["Books", "Fiction & Literature"]);

function toItem(r: AbResult, withDetails: boolean): CatalogItem | undefined {
  const title = nonBlank(r.trackName);
  if (!r.trackId || !title || (r.kind && r.kind !== "ebook")) return undefined;
  const genres = (r.genres ?? []).filter((g) => !GENERIC.has(g)).slice(0, 6);
  return {
    source: "applebooks", externalId: String(r.trackId), category: "books", title,
    creator: nonBlank(r.artistName), year: yearOf(r.releaseDate),
    imageUrl: r.artworkUrl100 ? largeArtwork(r.artworkUrl100) : undefined,
    link: r.trackViewUrl?.split("?uo=")[0],
    description: withDetails ? plainText(r.description) : undefined,
    metadata: compact({ genres: genres.length ? genres : undefined }),
    seasons: [],
  };
}

/** Books from the iTunes Search API's ebook store (no key). Fallback when Open Library is down. External id: track id. */
export const appleBooks: Provider = {
  id: "applebooks",
  name: "Apple Books",
  categories: ["books"],
  available: () => true,
  async search(ctx, q, _category, page) {
    const url = new URL(`${ORIGIN}/search`);
    url.searchParams.set("term", q);
    url.searchParams.set("media", "ebook");
    url.searchParams.set("entity", "ebook");
    url.searchParams.set("limit", String(Math.min(PAGE * page, 200)));
    const res = await ctx.fetchJson<{ results?: AbResult[] }>(url.toString());
    return (res.results ?? []).slice(PAGE * (page - 1), PAGE * page)
      .map((r) => toItem(r, false)).filter((x): x is CatalogItem => !!x);
  },
  async details(ctx, externalId) {
    if (!/^\d+$/.test(externalId)) return undefined;
    const res = await ctx.fetchJson<{ results?: AbResult[] }>(`${ORIGIN}/lookup?id=${externalId}`);
    for (const r of res.results ?? []) {
      const item = toItem(r, true);
      if (item) return item;
    }
    return undefined;
  },
};
