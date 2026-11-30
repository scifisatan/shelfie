import type { CatalogItem, Category } from "../schema";
import { compact, nonBlank, plainText, round1, yearOf } from "../text";
import type { Provider, ProviderContext } from "./types";

const ORIGIN = "https://kitsu.app/api/edge";
const PAGE = 20;
const JSON_API = "application/vnd.api+json";

interface KAttributes {
  canonicalTitle?: string; titles?: Record<string, string | null | undefined>; startDate?: string | null;
  subtype?: string | null; status?: string | null; episodeCount?: number | null; episodeLength?: number | null;
  chapterCount?: number | null; volumeCount?: number | null; averageRating?: string | null; synopsis?: string | null;
  posterImage?: { original?: string; large?: string; medium?: string } | null; slug?: string;
}
interface KResource {
  id: string; type: string; attributes: KAttributes & { role?: string; name?: string; title?: string };
  relationships?: Record<string, { data?: { type: string; id: string } | { type: string; id: string }[] | null }>;
}
interface KDocument<T> { data?: T; included?: KResource[] }

const FORMATS: Record<string, string> = { TV: "TV series", movie: "Movie", special: "Special", oneshot: "One-shot", novel: "Light novel" };
const STATUSES: Record<string, string> = { finished: "Finished", current: "Releasing", upcoming: "Not yet released", unreleased: "Not yet released", tba: "Not yet released" };
const label = (s: string) => (s.length <= 3 ? s.toUpperCase() : s.charAt(0).toUpperCase() + s.slice(1));

function toItem(r: KResource, category: Category, included: KResource[] = [], withDetails = false): CatalogItem {
  const a = r.attributes;
  const isManga = r.type === "manga";
  const english = nonBlank(a.titles?.en ?? undefined) ?? nonBlank(a.titles?.en_us ?? undefined);
  const canonical = nonBlank(a.canonicalTitle);
  const romaji = nonBlank(a.titles?.en_jp ?? undefined) ?? canonical;
  const byId = new Map(included.map((i) => [`${i.type}/${i.id}`, i]));
  const rel = (res: KResource | undefined, name: string) => {
    const d = res?.relationships?.[name]?.data;
    return (Array.isArray(d) ? d : d ? [d] : []).map((x) => byId.get(`${x.type}/${x.id}`)).filter((x): x is KResource => !!x);
  };
  const author = isManga
    ? rel(rel(r, "staff").find((s) => s.attributes.role?.startsWith("Story")), "person")[0]?.attributes.name
    : undefined;
  const genres = rel(r, "categories").map((c) => c.attributes.title).filter((t): t is string => !!t);
  const rating = a.averageRating ? Number.parseFloat(a.averageRating) : NaN;
  return {
    source: "kitsu",
    externalId: r.id,
    category: isManga ? "manga" : r.type === "anime" ? "anime" : category,
    title: english ?? canonical ?? "Untitled",
    creator: nonBlank(author),
    year: yearOf(a.startDate),
    imageUrl: a.posterImage?.large ?? a.posterImage?.original ?? a.posterImage?.medium,
    link: `https://kitsu.app/${isManga ? "manga" : "anime"}/${a.slug ?? r.id}`,
    description: withDetails ? plainText(a.synopsis) : undefined,
    metadata: compact({
      episodeCount: a.episodeCount ?? undefined,
      runtimeMinutes: a.episodeLength ?? undefined,
      chapters: a.chapterCount || undefined,
      volumes: a.volumeCount || undefined,
      genres: genres.length ? genres.slice(0, 6) : undefined,
      providerRating: Number.isFinite(rating) ? round1(rating / 10) : undefined,
      format: a.subtype ? FORMATS[a.subtype] ?? label(a.subtype) : undefined,
      status: a.status ? STATUSES[a.status] ?? label(a.status) : undefined,
      extras: english && romaji && english !== romaji ? { "Romaji title": romaji } : undefined,
    }),
    seasons: [],
  };
}

const kind = (category: Category) => (category === "manga" ? "manga" : "anime");
const include = (category: Category) => (category === "manga" ? "categories,staff.person" : "categories");

function get<T>(ctx: ProviderContext, url: URL): Promise<KDocument<T>> {
  return ctx.fetchJson<KDocument<T>>(url.toString(), { headers: { Accept: JSON_API } });
}

/**
 * Anime and manga from Kitsu (no key). Fallback for AniList, which refuses some requests from
 * Cloudflare Workers. External id: Kitsu media id.
 */
export const kitsu: Provider = {
  id: "kitsu",
  name: "Kitsu",
  categories: ["anime", "manga"],
  available: () => true,
  async search(ctx, q, category, page) {
    const url = new URL(`${ORIGIN}/${kind(category)}`);
    url.searchParams.set("filter[text]", q);
    url.searchParams.set("page[limit]", String(PAGE));
    url.searchParams.set("page[offset]", String(PAGE * (page - 1)));
    if (category === "manga") url.searchParams.set("include", "staff.person");
    const res = await get<KResource[]>(ctx, url);
    return (res.data ?? []).map((r) => toItem(r, category, res.included));
  },
  async details(ctx, externalId, category) {
    if (!/^\d+$/.test(externalId)) return undefined;
    const url = new URL(`${ORIGIN}/${kind(category)}/${externalId}`);
    url.searchParams.set("include", include(category));
    const res = await get<KResource>(ctx, url);
    return res.data ? toItem(res.data, category, res.included, true) : undefined;
  },
};
