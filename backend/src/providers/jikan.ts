import type { CatalogItem, Category } from "../schema";
import { compact, nonBlank, plainText, round1, yearOf } from "../text";
import type { Provider, ProviderContext } from "./types";

const ORIGIN = "https://api.jikan.moe/v4";
const PAGE = 20;

interface JNamed { name?: string }
interface JMedia {
  mal_id: number; url?: string; type?: string | null; title?: string; title_english?: string | null;
  images?: { jpg?: { image_url?: string; large_image_url?: string }; webp?: { large_image_url?: string } };
  synopsis?: string | null; status?: string | null; score?: number | null; year?: number | null;
  aired?: { from?: string | null }; published?: { from?: string | null };
  episodes?: number | null; duration?: string | null; chapters?: number | null; volumes?: number | null;
  genres?: JNamed[]; studios?: JNamed[]; authors?: JNamed[];
}

const FORMATS: Record<string, string> = { TV: "TV series", Movie: "Movie", "One-shot": "One-shot", "Light Novel": "Light novel" };
const STATUSES: Record<string, string> = {
  "Finished Airing": "Finished", Finished: "Finished", "Currently Airing": "Releasing", Publishing: "Releasing",
  "Not yet aired": "Not yet released", "Not yet published": "Not yet released", "On Hiatus": "On hiatus", Discontinued: "Cancelled",
};

/** MAL names people "Family, Given"; show them as "Given Family". */
const personName = (n: string | undefined) => (n?.includes(", ") ? n.split(", ").reverse().join(" ") : n);
/** "24 min per ep" / "1 hr 50 min" -> minutes. */
function minutes(duration: string | null | undefined): number | undefined {
  if (!duration) return undefined;
  const h = /(\d+)\s*hr/.exec(duration)?.[1];
  const m = /(\d+)\s*min/.exec(duration)?.[1];
  const total = (h ? Number(h) * 60 : 0) + (m ? Number(m) : 0);
  return total > 0 ? total : undefined;
}

function toItem(m: JMedia, category: Category, withDetails: boolean): CatalogItem {
  const isManga = category === "manga";
  const english = nonBlank(m.title_english ?? undefined);
  const romaji = nonBlank(m.title);
  return {
    source: "jikan",
    externalId: String(m.mal_id),
    category,
    title: english ?? romaji ?? "Untitled",
    creator: nonBlank(isManga ? personName(m.authors?.[0]?.name) : m.studios?.[0]?.name),
    year: m.year ?? yearOf(isManga ? m.published?.from : m.aired?.from),
    imageUrl: m.images?.jpg?.large_image_url ?? m.images?.webp?.large_image_url ?? m.images?.jpg?.image_url,
    link: m.url ?? `https://myanimelist.net/${isManga ? "manga" : "anime"}/${m.mal_id}`,
    description: withDetails ? plainText(m.synopsis) : undefined,
    metadata: compact({
      episodeCount: m.episodes ?? undefined,
      runtimeMinutes: minutes(m.duration),
      chapters: m.chapters ?? undefined,
      volumes: m.volumes ?? undefined,
      genres: (m.genres ?? []).map((g) => g.name).filter((g): g is string => !!g).slice(0, 6),
      providerRating: m.score != null ? round1(m.score) : undefined,
      format: m.type ? FORMATS[m.type] ?? m.type : undefined,
      status: m.status ? STATUSES[m.status] ?? m.status : undefined,
      extras: english && romaji && english !== romaji ? { "Romaji title": romaji } : undefined,
    }),
    seasons: [],
  };
}

const kind = (category: Category) => (category === "manga" ? "manga" : "anime");

/**
 * Anime and manga from Jikan, the unofficial MyAnimeList API (no key; 3 requests/second). Last fallback
 * after AniList and Kitsu. External id: MyAnimeList id.
 */
export const jikan: Provider = {
  id: "jikan",
  name: "MyAnimeList (Jikan)",
  categories: ["anime", "manga"],
  available: () => true,
  async search(ctx: ProviderContext, q, category, page) {
    const url = new URL(`${ORIGIN}/${kind(category)}`);
    url.searchParams.set("q", q);
    url.searchParams.set("page", String(page));
    url.searchParams.set("limit", String(PAGE));
    const res = await ctx.fetchJson<{ data?: JMedia[] }>(url.toString());
    return (res.data ?? []).map((m) => toItem(m, category, false));
  },
  async details(ctx, externalId, category) {
    if (!/^\d+$/.test(externalId)) return undefined;
    const res = await ctx.fetchJson<{ data?: JMedia }>(`${ORIGIN}/${kind(category)}/${externalId}`);
    return res.data ? toItem(res.data, category, true) : undefined;
  },
};
