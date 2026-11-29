import type { CatalogItem, SeasonInfo } from "../schema";
import { compact, nonBlank, plainText, yearOf } from "../text";
import type { Provider } from "./types";

const ORIGIN = "https://api.tvmaze.com";

interface TmShow {
  id: number; name: string; url?: string; genres?: string[]; status?: string; runtime?: number | null;
  averageRuntime?: number | null; premiered?: string | null; rating?: { average?: number | null };
  network?: { name?: string } | null; webChannel?: { name?: string } | null;
  image?: { medium?: string; original?: string } | null; summary?: string | null;
  _embedded?: {
    seasons?: { number: number; name?: string; episodeOrder?: number | null; premiereDate?: string | null }[];
    episodes?: { season: number; number: number | null; name?: string; airdate?: string; runtime?: number | null }[];
  };
}

function toItem(s: TmShow, withDetails: boolean): CatalogItem {
  const episodes = (s._embedded?.episodes ?? []).filter((e) => e.number != null);
  const seasons: SeasonInfo[] = (s._embedded?.seasons ?? []).map((season) => {
    const eps = episodes.filter((e) => e.season === season.number).map((e) => compact({
      season: e.season, number: e.number!, title: nonBlank(e.name), airDate: nonBlank(e.airdate), runtimeMinutes: e.runtime ?? undefined,
    }));
    return compact({
      number: season.number, name: nonBlank(season.name),
      episodeCount: season.episodeOrder ?? (eps.length || undefined),
      airDate: nonBlank(season.premiereDate ?? undefined),
      episodes: eps,
    }) as SeasonInfo;
  }).map((x) => ({ ...x, episodes: x.episodes ?? [] }));
  const channel = s.network?.name ?? s.webChannel?.name;
  const epCount = seasons.reduce((n, x) => n + x.episodes.length, 0);
  return {
    source: "tvmaze", externalId: String(s.id), category: "tv", title: s.name,
    creator: channel, year: yearOf(s.premiered), imageUrl: s.image?.original ?? s.image?.medium, link: s.url,
    description: withDetails ? plainText(s.summary) : undefined,
    metadata: compact({
      runtimeMinutes: s.runtime ?? s.averageRuntime ?? undefined,
      genres: s.genres,
      providerRating: s.rating?.average ?? undefined,
      status: s.status,
      network: channel,
      releaseDate: nonBlank(s.premiered ?? undefined),
      seasonCount: withDetails && seasons.length ? seasons.length : undefined,
      episodeCount: withDetails && epCount ? epCount : undefined,
    }),
    seasons,
  };
}

/** TV from TVmaze (no key): the fallback when TMDB has no key. Details include seasons and episodes. */
export const tvMaze: Provider = {
  id: "tvmaze",
  name: "TVmaze",
  categories: ["tv"],
  available: () => true,
  async search(ctx, q, _category, page) {
    if (page > 1) return []; // TVmaze search is a single page of the best matches.
    const hits = await ctx.fetchJson<{ show: TmShow }[]>(`${ORIGIN}/search/shows?q=${encodeURIComponent(q)}`);
    return hits.map((h) => toItem(h.show, false));
  },
  async details(ctx, externalId) {
    const show = await ctx.fetchJson<TmShow>(`${ORIGIN}/shows/${encodeURIComponent(externalId)}?embed[]=seasons&embed[]=episodes`);
    return toItem(show, true);
  },
};
