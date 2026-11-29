import type { CatalogItem } from "../schema";
import { compact, joinNames, nonBlank, plainText, round1, yearOf } from "../text";
import { ProviderError, type Provider, type ProviderContext } from "./types";

const ORIGIN = "https://api.rawg.io";
type Named = { name?: string };
interface Game {
  id: number; slug?: string; name: string; released?: string | null; background_image?: string | null;
  rating?: number; metacritic?: number | null; playtime?: number; description?: string; description_raw?: string;
  website?: string; platforms?: { platform?: Named }[] | null; genres?: Named[]; developers?: Named[]; publishers?: Named[];
}

const names = (xs?: Named[] | null) => (xs ?? []).map((x) => x.name).filter((n): n is string => !!n);

function get<T>(ctx: ProviderContext, path: string, params: Record<string, string> = {}): Promise<T> {
  const key = ctx.env.RAWG_KEY?.trim();
  if (!key) throw new ProviderError("RAWG is not configured", 503);
  const url = new URL(ORIGIN + path);
  for (const [k, v] of Object.entries(params)) url.searchParams.set(k, v);
  url.searchParams.set("key", key);
  return ctx.fetchJson<T>(url.toString());
}

function toItem(g: Game, withDetails: boolean): CatalogItem {
  return {
    source: "rawg", externalId: String(g.id), category: "games", title: g.name,
    creator: joinNames(names(g.developers)),
    year: yearOf(g.released), imageUrl: g.background_image ?? undefined,
    link: `https://rawg.io/games/${g.slug ?? g.id}`,
    description: withDetails ? plainText(g.description_raw ?? g.description) : undefined,
    metadata: compact({
      platforms: (g.platforms ?? []).map((p) => p.platform?.name).filter((n): n is string => !!n),
      genres: names(g.genres),
      // RAWG rates out of 5.
      providerRating: g.rating && g.rating > 0 ? round1(g.rating * 2) : undefined,
      releaseDate: nonBlank(g.released ?? undefined),
      runtimeMinutes: g.playtime && g.playtime > 0 ? g.playtime * 60 : undefined,
      extras: compact({
        Metacritic: g.metacritic != null ? String(g.metacritic) : undefined,
        Publisher: names(g.publishers).join(", ") || undefined,
        Website: nonBlank(g.website),
      }) as Record<string, string>,
    }),
    seasons: [],
  };
}

/** Video games from RAWG. Key: RAWG_KEY (Worker secret). External id: RAWG game id. */
export const rawg: Provider = {
  id: "rawg",
  name: "RAWG",
  categories: ["games"],
  available: (env) => !!env.RAWG_KEY?.trim(),
  unavailableReason: "RAWG is not configured on the server",
  async search(ctx, q, _category, page) {
    const res = await get<{ results?: Game[] }>(ctx, "/api/games", { search: q, page_size: "20", page: String(page) });
    return (res.results ?? []).map((g) => toItem(g, false));
  },
  async details(ctx, id) {
    return toItem(await get<Game>(ctx, `/api/games/${encodeURIComponent(id)}`), true);
  },
};
