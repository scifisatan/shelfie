import { CATEGORIES, type Category, type CategoryInfo, MIN_QUERY_LENGTH } from "../schema";
import { aniList } from "./anilist";
import { appleBooks } from "./applebooks";
import { iTunes } from "./itunes";
import { jikan } from "./jikan";
import { kitsu } from "./kitsu";
import { openLibrary } from "./openlibrary";
import { photon } from "./photon";
import { rawg } from "./rawg";
import { tmdb } from "./tmdb";
import { tvMaze } from "./tvmaze";
import type { Provider } from "./types";

/**
 * In order of preference per category: TV uses TMDB, and TVmaze when TMDB has no key. Later providers
 * are also fallbacks when an earlier one is down or blocks us (see [searchChain]): Kitsu, then Jikan, for AniList;
 * Apple Books for Open Library.
 */
export const PROVIDERS: Provider[] = [tmdb, tvMaze, openLibrary, appleBooks, aniList, kitsu, jikan, iTunes, rawg, photon];

/** How long a provider that failed with an outage is skipped, per Worker isolate. */
export const COOLDOWN_MS = 5 * 60 * 1000;
const cooldownUntil = new Map<string, number>();

export function markDown(provider: Provider, now = Date.now()) {
  cooldownUntil.set(provider.id, now + COOLDOWN_MS);
}

export function isCoolingDown(provider: Provider, now = Date.now()): boolean {
  const until = cooldownUntil.get(provider.id);
  if (until === undefined) return false;
  if (until > now) return true;
  cooldownUntil.delete(provider.id);
  return false;
}

/** Test hook. */
export function resetCooldowns() {
  cooldownUntil.clear();
}

/**
 * Available providers for a category in the order to try them: the preferred one first, then
 * fallbacks. Providers in cooldown move to the end, so they are still tried if everything else fails.
 */
export function searchChain(category: Category, env: Env, now = Date.now()): Provider[] {
  const available = PROVIDERS.filter((p) => p.categories.includes(category) && p.available(env));
  return [...available.filter((p) => !isCoolingDown(p, now)), ...available.filter((p) => isCoolingDown(p, now))];
}

/**
 * BoardGameGeek's XML API2 now requires a registered app and a Bearer token (unauthenticated requests
 * get 401, checked November 2026), so board games are manual for now, like wines, beers and links.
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
