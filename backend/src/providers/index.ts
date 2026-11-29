import { CATEGORIES, type Category, type CategoryInfo, MIN_QUERY_LENGTH } from "../schema";
import { aniList } from "./anilist";
import { iTunes } from "./itunes";
import { openLibrary } from "./openlibrary";
import { photon } from "./photon";
import { rawg } from "./rawg";
import { tmdb } from "./tmdb";
import { tvMaze } from "./tvmaze";
import type { Provider } from "./types";

/** In order of preference per category: TV uses TMDB, and TVmaze when TMDB has no key. */
export const PROVIDERS: Provider[] = [tmdb, tvMaze, openLibrary, aniList, iTunes, rawg, photon];

/**
 * BoardGameGeek's XML API2 now requires a registered app and a Bearer token (unauthenticated requests
 * get 401, checked November 2026), so board games are manual for now, like wines, beers, links and to-dos.
 */
const NOTES: Partial<Record<Category, string>> = {
  board_games: "BoardGameGeek search needs a registered API token, coming later. Add board games manually.",
};

export function providerById(id: string): Provider | undefined {
  return PROVIDERS.find((p) => p.id === id);
}

export interface Selection {
  provider?: Provider;
  notice?: string;
}

export function selectProvider(category: Category, env: Env): Selection {
  const all = PROVIDERS.filter((p) => p.categories.includes(category));
  const available = all.filter((p) => p.available(env));
  const missing = all.filter((p) => !p.available(env));
  if (available.length === 0) {
    return { notice: missing[0]?.unavailableReason ? `${missing[0].unavailableReason}. Add items manually.` : NOTES[category] ?? "No search for this category yet. Add items manually." };
  }
  const provider = available[0]!;
  const reason = missing[0]?.unavailableReason;
  return { provider, notice: reason ? `${reason}; showing ${provider.name} results.` : undefined };
}

export function categoryInfo(env: Env): CategoryInfo[] {
  return CATEGORIES.map((category) => {
    const { provider, notice } = selectProvider(category, env);
    return {
      category,
      searchable: !!provider,
      source: provider?.id,
      sourceName: provider?.name,
      notice,
      minQueryLength: provider?.minQueryLength ?? MIN_QUERY_LENGTH,
    };
  });
}
