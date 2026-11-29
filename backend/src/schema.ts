import { z } from "zod";

/**
 * The normalized catalog shapes, defined once here and mirrored as @Serializable Kotlin classes in
 * app/shared (app.shelfie.model.CatalogModels.kt). Images are always provider URLs, never stored.
 */
export const CATEGORIES = [
  "movies", "tv", "books", "games", "board_games", "anime", "manga",
  "podcasts", "albums", "wines", "beers", "links", "places",
] as const;
export const Category = z.enum(CATEGORIES);
export type Category = z.infer<typeof Category>;

/**
 * Item status, stored as these keys (app: ItemStatus). Every category has planned and completed;
 * in_progress and dropped only exist for categories with an in-between state (not wines, beers,
 * links or places). Labels are per category on the client ("Not started" / "Watching" / "Watched").
 */
export const ITEM_STATUSES = ["planned", "in_progress", "completed", "dropped"] as const;
export const ItemStatus = z.enum(ITEM_STATUSES);
export type ItemStatus = z.infer<typeof ItemStatus>;

export const ItemMetadata = z.object({
  runtimeMinutes: z.number().int().optional(),
  seasonCount: z.number().int().optional(),
  episodeCount: z.number().int().optional(),
  pageCount: z.number().int().optional(),
  trackCount: z.number().int().optional(),
  chapters: z.number().int().optional(),
  volumes: z.number().int().optional(),
  platforms: z.array(z.string()).optional(),
  genres: z.array(z.string()).optional(),
  /** Normalized to 0-10. */
  providerRating: z.number().optional(),
  format: z.string().optional(),
  status: z.string().optional(),
  network: z.string().optional(),
  releaseDate: z.string().optional(),
  watchProviders: z.array(z.string()).optional(),
  address: z.string().optional(),
  latitude: z.number().optional(),
  longitude: z.number().optional(),
  /** Anything else worth a row, label -> value. */
  extras: z.record(z.string(), z.string()).optional(),
});
export type ItemMetadata = z.infer<typeof ItemMetadata>;

export const EpisodeInfo = z.object({
  season: z.number().int(),
  number: z.number().int(),
  title: z.string().optional(),
  airDate: z.string().optional(),
  runtimeMinutes: z.number().int().optional(),
});
export type EpisodeInfo = z.infer<typeof EpisodeInfo>;

export const SeasonInfo = z.object({
  number: z.number().int(),
  name: z.string().optional(),
  episodeCount: z.number().int().optional(),
  airDate: z.string().optional(),
  episodes: z.array(EpisodeInfo).default([]),
});
export type SeasonInfo = z.infer<typeof SeasonInfo>;

export const CatalogItem = z.object({
  /** Provider id, e.g. "tmdb". Saved on the item as `source`. */
  source: z.string(),
  externalId: z.string(),
  category: Category,
  title: z.string(),
  /** Director, author, studio, developer, artist, host, or locality. */
  creator: z.string().optional(),
  year: z.number().int().optional(),
  imageUrl: z.string().optional(),
  link: z.string().optional(),
  description: z.string().optional(),
  metadata: ItemMetadata.default({}),
  /** TV details only. */
  seasons: z.array(SeasonInfo).default([]),
});
export type CatalogItem = z.infer<typeof CatalogItem>;

export const SearchResponse = z.object({
  category: Category,
  query: z.string(),
  page: z.number().int(),
  source: z.string(),
  sourceName: z.string(),
  notice: z.string().optional(),
  results: z.array(CatalogItem),
});
export type SearchResponse = z.infer<typeof SearchResponse>;

export const CategoryInfo = z.object({
  category: Category,
  searchable: z.boolean(),
  source: z.string().optional(),
  sourceName: z.string().optional(),
  notice: z.string().optional(),
  minQueryLength: z.number().int(),
});
export type CategoryInfo = z.infer<typeof CategoryInfo>;

// Request validation.
export const MIN_QUERY_LENGTH = 2;
export const MAX_QUERY_LENGTH = 100;
export const MAX_PAGE = 10;
export const PAGE_SIZE = 20;

export const SearchQuery = z.object({
  category: Category,
  q: z.string().trim().min(MIN_QUERY_LENGTH).max(MAX_QUERY_LENGTH),
  page: z.coerce.number().int().min(1).max(MAX_PAGE).default(1),
});

export const ItemParams = z.object({
  source: z.string().regex(/^[a-z0-9_-]{1,32}$/),
  externalId: z.string().regex(/^[A-Za-z0-9_.:-]{1,64}$/),
});

export const ItemQuery = z.object({ category: Category.optional() });
