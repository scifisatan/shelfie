import type { CatalogItem, Category } from "../schema";
import { compact, nonBlank, yearOf } from "../text";
import type { Provider } from "./types";

const ORIGIN = "https://itunes.apple.com";
const PAGE = 20;

interface ItResult {
  wrapperType?: string; kind?: string; collectionId?: number; collectionName?: string; artistName?: string;
  collectionViewUrl?: string; artworkUrl100?: string; artworkUrl600?: string; trackCount?: number;
  releaseDate?: string; primaryGenreName?: string; feedUrl?: string; copyright?: string;
}

/** Artwork URLs end in `/100x100bb.jpg`; larger sizes can be requested. */
export const largeArtwork = (url: string) => url.replace(/\/\d+x\d+bb\./, "/600x600bb.");

function toItem(r: ItResult, category: Category): CatalogItem | undefined {
  const title = nonBlank(r.collectionName);
  if (!r.collectionId || !title) return undefined;
  const isPodcast = r.kind === "podcast" || category === "podcasts";
  if (!isPodcast && r.wrapperType !== "collection") return undefined;
  return {
    source: "itunes", externalId: String(r.collectionId), category: isPodcast ? "podcasts" : "albums", title,
    creator: nonBlank(r.artistName), year: yearOf(r.releaseDate),
    imageUrl: r.artworkUrl600 ?? (r.artworkUrl100 ? largeArtwork(r.artworkUrl100) : undefined),
    link: r.collectionViewUrl?.split("?uo=")[0],
    metadata: compact({
      trackCount: isPodcast ? undefined : r.trackCount,
      episodeCount: isPodcast ? r.trackCount : undefined,
      genres: r.primaryGenreName ? [r.primaryGenreName] : undefined,
      releaseDate: isPodcast ? undefined : r.releaseDate?.slice(0, 10),
      extras: compact({ Feed: isPodcast ? r.feedUrl : undefined, Label: r.copyright }) as Record<string, string>,
    }),
    seasons: [],
  };
}

/** Albums and podcasts from the iTunes Search API (no key). External id: collection id. */
export const iTunes: Provider = {
  id: "itunes",
  name: "Apple (iTunes Search)",
  categories: ["albums", "podcasts"],
  available: () => true,
  async search(ctx, q, category, page) {
    const podcast = category === "podcasts";
    const url = new URL(`${ORIGIN}/search`);
    url.searchParams.set("term", q);
    url.searchParams.set("media", podcast ? "podcast" : "music");
    url.searchParams.set("entity", podcast ? "podcast" : "album");
    // No paging parameter: ask for enough results and slice the requested page.
    url.searchParams.set("limit", String(Math.min(PAGE * page, 200)));
    const res = await ctx.fetchJson<{ results?: ItResult[] }>(url.toString());
    return (res.results ?? []).slice(PAGE * (page - 1), PAGE * page)
      .map((r) => toItem(r, category)).filter((x): x is CatalogItem => !!x);
  },
  async details(ctx, externalId, category) {
    const res = await ctx.fetchJson<{ results?: ItResult[] }>(`${ORIGIN}/lookup?id=${encodeURIComponent(externalId)}`);
    for (const r of res.results ?? []) {
      const item = toItem(r, category);
      if (item) return item;
    }
    return undefined;
  },
};
