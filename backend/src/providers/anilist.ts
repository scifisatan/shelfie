import type { CatalogItem, Category } from "../schema";
import { compact, nonBlank, plainText, round1 } from "../text";
import type { Provider, ProviderContext } from "./types";

const ORIGIN = "https://graphql.anilist.co";
const FIELDS = `id type format title { romaji english } startDate { year } coverImage { extraLarge large }
  episodes duration chapters volumes genres averageScore status siteUrl
  studios(isMain: true) { nodes { name } }
  staff(perPage: 4, sort: RELEVANCE) { edges { role node { name { full } } } }`;
const SEARCH = `query ($q: String, $type: MediaType, $page: Int) { Page(page: $page, perPage: 20) { media(search: $q, type: $type, sort: SEARCH_MATCH) { ${FIELDS} } } }`;
const DETAILS = `query ($id: Int) { Media(id: $id) { ${FIELDS} description(asHtml: false) } }`;

interface AlMedia {
  id: number; type?: string; format?: string; title?: { romaji?: string; english?: string | null };
  startDate?: { year?: number | null }; coverImage?: { extraLarge?: string; large?: string };
  description?: string; episodes?: number | null; duration?: number | null; chapters?: number | null; volumes?: number | null;
  genres?: string[]; averageScore?: number | null; status?: string; siteUrl?: string;
  studios?: { nodes?: { name?: string }[] }; staff?: { edges?: { role?: string; node?: { name?: { full?: string } } }[] };
}

const FORMATS: Record<string, string> = { TV: "TV series", TV_SHORT: "TV short", MOVIE: "Movie", ONE_SHOT: "One-shot", NOVEL: "Light novel" };
const STATUSES: Record<string, string> = { FINISHED: "Finished", RELEASING: "Releasing", NOT_YET_RELEASED: "Not yet released", CANCELLED: "Cancelled", HIATUS: "On hiatus" };
const label = (s: string) => s.charAt(0) + s.slice(1).toLowerCase().replace(/_/g, " ");

function toItem(m: AlMedia, category: Category, withDetails: boolean): CatalogItem {
  const isManga = m.type === "MANGA";
  const creator = isManga
    ? m.staff?.edges?.find((e) => e.role?.startsWith("Story"))?.node?.name?.full
    : m.studios?.nodes?.[0]?.name;
  const english = nonBlank(m.title?.english ?? undefined);
  const romaji = nonBlank(m.title?.romaji);
  return {
    source: "anilist",
    externalId: String(m.id),
    category: isManga ? "manga" : m.type === "ANIME" ? "anime" : category,
    title: english ?? romaji ?? "Untitled",
    creator: nonBlank(creator),
    year: m.startDate?.year ?? undefined,
    imageUrl: m.coverImage?.extraLarge ?? m.coverImage?.large,
    link: m.siteUrl ?? `https://anilist.co/${isManga ? "manga" : "anime"}/${m.id}`,
    description: withDetails ? plainText(m.description) : undefined,
    metadata: compact({
      episodeCount: m.episodes ?? undefined,
      runtimeMinutes: m.duration ?? undefined,
      chapters: m.chapters ?? undefined,
      volumes: m.volumes ?? undefined,
      genres: m.genres,
      providerRating: m.averageScore != null ? round1(m.averageScore / 10) : undefined,
      format: m.format ? FORMATS[m.format] ?? (m.format.length <= 3 ? m.format : label(m.format)) : undefined,
      status: m.status ? STATUSES[m.status] ?? m.status : undefined,
      extras: english && romaji && english !== romaji ? { "Romaji title": romaji } : undefined,
    }),
    seasons: [],
  };
}

async function graphql<T>(ctx: ProviderContext, query: string, variables: Record<string, unknown>): Promise<T> {
  return ctx.fetchJson<T>(ORIGIN, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ query, variables }),
  });
}

/** Anime and manga from AniList GraphQL (no key; 90 requests/minute). External id: AniList media id. */
export const aniList: Provider = {
  id: "anilist",
  name: "AniList",
  categories: ["anime", "manga"],
  available: () => true,
  async search(ctx, q, category, page) {
    const res = await graphql<{ data?: { Page?: { media?: AlMedia[] } } }>(ctx, SEARCH, {
      q, type: category === "manga" ? "MANGA" : "ANIME", page,
    });
    return (res.data?.Page?.media ?? []).map((m) => toItem(m, category, false));
  },
  async details(ctx, externalId, category) {
    const id = Number.parseInt(externalId, 10);
    if (!Number.isFinite(id)) return undefined;
    const res = await graphql<{ data?: { Media?: AlMedia } }>(ctx, DETAILS, { id });
    return res.data?.Media ? toItem(res.data.Media, category, true) : undefined;
  },
};
