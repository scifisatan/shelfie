import type { CatalogItem, Category, EpisodeInfo, SeasonInfo } from "../schema";
import { compact, joinNames, nonBlank, plainText, round1, yearOf } from "../text";
import { ProviderError, type Provider, type ProviderContext } from "./types";

const ORIGIN = "https://api.themoviedb.org";
const WATCH_REGION = "US";

export const posterUrl = (path?: string | null) => (path?.startsWith("/") ? `https://image.tmdb.org/t/p/w500${path}` : undefined);

type Named = { name?: string };
interface Search {
  id: number; title?: string; name?: string; original_title?: string; original_name?: string; release_date?: string;
  first_air_date?: string; poster_path?: string | null; overview?: string; vote_average?: number; vote_count?: number;
}
interface WatchProviders { results?: Record<string, { flatrate?: { provider_name?: string }[] }> }
interface Movie extends Search {
  tagline?: string; runtime?: number; status?: string; imdb_id?: string; genres?: Named[];
  credits?: { crew?: { name?: string; job?: string }[] }; "watch/providers"?: WatchProviders;
}
interface Tv extends Search {
  status?: string; number_of_seasons?: number; number_of_episodes?: number; episode_run_time?: number[];
  genres?: Named[]; networks?: Named[]; created_by?: Named[];
  seasons?: { season_number: number; name?: string; episode_count?: number; air_date?: string | null }[];
  "watch/providers"?: WatchProviders;
}
interface SeasonDetails {
  episodes?: { season_number?: number; episode_number: number; name?: string; air_date?: string | null; runtime?: number | null }[];
}

const rating = (r: Search) => (r.vote_average && (r.vote_count ?? 0) > 0 ? round1(r.vote_average) : undefined);
const flatrate = (w?: WatchProviders) =>
  [...new Set((w?.results?.[WATCH_REGION]?.flatrate ?? []).map((p) => p.provider_name).filter((n): n is string => !!n))];

/** v3 API keys go in `api_key`; v4 read access tokens (JWTs) go in a Bearer header. */
function get<T>(ctx: ProviderContext, path: string, params: Record<string, string> = {}): Promise<T> {
  const key = ctx.env.TMDB_KEY?.trim();
  if (!key) throw new ProviderError("TMDB is not configured", 503);
  const url = new URL(ORIGIN + path);
  for (const [k, v] of Object.entries(params)) url.searchParams.set(k, v);
  const headers: Record<string, string> = {};
  if (key.startsWith("eyJ")) headers.Authorization = `Bearer ${key}`;
  else url.searchParams.set("api_key", key);
  return ctx.fetchJson<T>(url.toString(), { headers });
}

function searchItem(r: Search, category: Category): CatalogItem {
  const tv = category === "tv";
  const date = tv ? r.first_air_date : r.release_date;
  return {
    source: "tmdb", externalId: String(r.id), category: tv ? "tv" : "movies",
    title: (tv ? r.name : r.title) ?? r.original_title ?? r.original_name ?? "Untitled",
    year: yearOf(date), imageUrl: posterUrl(r.poster_path),
    link: `https://www.themoviedb.org/${tv ? "tv" : "movie"}/${r.id}`,
    description: plainText(r.overview),
    metadata: compact({ providerRating: rating(r), releaseDate: nonBlank(date) }),
    seasons: [],
  };
}

async function movieDetails(ctx: ProviderContext, id: string): Promise<CatalogItem> {
  const m = await get<Movie>(ctx, `/3/movie/${encodeURIComponent(id)}`, { append_to_response: "credits,watch/providers" });
  return {
    source: "tmdb", externalId: String(m.id), category: "movies", title: m.title ?? m.original_title ?? "Untitled",
    creator: joinNames((m.credits?.crew ?? []).filter((c) => c.job === "Director").map((c) => c.name)),
    year: yearOf(m.release_date), imageUrl: posterUrl(m.poster_path),
    link: `https://www.themoviedb.org/movie/${m.id}`,
    description: plainText(m.overview),
    metadata: compact({
      runtimeMinutes: m.runtime || undefined,
      genres: (m.genres ?? []).map((g) => g.name).filter((n): n is string => !!n),
      providerRating: rating(m),
      releaseDate: nonBlank(m.release_date),
      status: m.status,
      watchProviders: flatrate(m["watch/providers"]),
      extras: compact({
        Tagline: nonBlank(m.tagline),
        IMDb: nonBlank(m.imdb_id) ? `https://www.imdb.com/title/${m.imdb_id}` : undefined,
      }) as Record<string, string>,
    }),
    seasons: [],
  };
}

async function tvDetails(ctx: ProviderContext, id: string): Promise<CatalogItem> {
  const path = `/3/tv/${encodeURIComponent(id)}`;
  const t = await get<Tv>(ctx, path, { append_to_response: "watch/providers" });
  const numbers = (t.seasons ?? []).map((s) => s.season_number);
  // Episodes come per season; TMDB allows up to 20 appended sub-requests per call.
  const episodes = new Map<number, EpisodeInfo[]>();
  for (let i = 0; i < numbers.length; i += 20) {
    const chunk = numbers.slice(i, i + 20);
    const obj = await get<Record<string, SeasonDetails>>(ctx, path, {
      append_to_response: chunk.map((n) => `season/${n}`).join(","),
    });
    for (const n of chunk) {
      const s = obj[`season/${n}`];
      if (!s) continue;
      episodes.set(n, (s.episodes ?? []).map((e) => compact({
        season: e.season_number ?? n, number: e.episode_number, title: nonBlank(e.name),
        airDate: nonBlank(e.air_date ?? undefined), runtimeMinutes: e.runtime ?? undefined,
      }) as EpisodeInfo));
    }
  }
  const seasons: SeasonInfo[] = (t.seasons ?? []).map((s) => ({
    ...compact({ number: s.season_number, name: nonBlank(s.name), episodeCount: s.episode_count, airDate: nonBlank(s.air_date ?? undefined) }),
    episodes: episodes.get(s.season_number) ?? [],
  }) as SeasonInfo);
  const network = t.networks?.[0]?.name;
  return {
    source: "tmdb", externalId: String(t.id), category: "tv", title: t.name ?? t.original_name ?? "Untitled",
    creator: joinNames((t.created_by ?? []).map((c) => c.name)) ?? network,
    year: yearOf(t.first_air_date), imageUrl: posterUrl(t.poster_path),
    link: `https://www.themoviedb.org/tv/${t.id}`,
    description: plainText(t.overview),
    metadata: compact({
      runtimeMinutes: t.episode_run_time?.[0],
      seasonCount: t.number_of_seasons,
      episodeCount: t.number_of_episodes,
      genres: (t.genres ?? []).map((g) => g.name).filter((n): n is string => !!n),
      providerRating: rating(t),
      status: t.status,
      network,
      releaseDate: nonBlank(t.first_air_date),
      watchProviders: flatrate(t["watch/providers"]),
    }),
    seasons,
  };
}

/**
 * Movies and TV from TMDB. Key: TMDB_KEY (Worker secret). This product uses the TMDB API but is not
 * endorsed or certified by TMDB. External id: TMDB id.
 */
export const tmdb: Provider = {
  id: "tmdb",
  name: "TMDB",
  categories: ["movies", "tv"],
  available: (env) => !!env.TMDB_KEY?.trim(),
  unavailableReason: "TMDB is not configured on the server",
  async search(ctx, q, category, page) {
    const res = await get<{ results?: Search[] }>(ctx, category === "tv" ? "/3/search/tv" : "/3/search/movie", {
      query: q, include_adult: "false", page: String(page),
    });
    return (res.results ?? []).map((r) => searchItem(r, category));
  },
  details: (ctx, id, category) => (category === "tv" ? tvDetails(ctx, id) : movieDetails(ctx, id)),
};
