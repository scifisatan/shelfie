import type { CatalogItem, Category } from "./schema";

/** Where a response came from; sent to clients as `x-shelfie-cache`. */
export type CacheSource = "edge" | "d1" | "miss" | "stale";

export interface Cached<T> {
  value: T;
  source: CacheSource;
  fetchedAt: number;
}

export const SEARCH_TTL_SECONDS = 24 * 60 * 60;
export const ITEM_TTL_SECONDS = 7 * 24 * 60 * 60;
/** At most this many search hits are upserted into catalog_item per search miss (one D1 batch). */
export const CATALOG_ROWS_PER_SEARCH = 20;

export interface SearchPayload {
  source: string;
  results: CatalogItem[];
}

/** Lowercased, trimmed, inner whitespace collapsed: "  Dune  Part " and "dune part" share a cache entry. */
export function normalizeQuery(q: string): string {
  return q.trim().toLowerCase().replace(/\s+/g, " ");
}

export function searchKey(category: Category, source: string, page: number, query: string): string {
  return `search:v1:${category}:${source}:${page}:${normalizeQuery(query)}`;
}

const EDGE_ORIGIN = "https://cache.shelfie.internal";

interface EdgeEnvelope<T> {
  fetchedAt: number;
  value: T;
}

/**
 * Two cache layers in front of the providers:
 *   1. Workers Cache API (per data center, free): fastest, may be evicted at any time.
 *   2. D1 (`search_cache`, `catalog_item`): durable, shared by all data centers.
 * Lookup order: edge -> D1 (if fresh) -> provider -> write D1 + edge. If the provider fails,
 * stale D1 data is served instead of an error.
 */
export class CatalogCache {
  constructor(
    private readonly db: D1Database,
    private readonly waitUntil: (p: Promise<unknown>) => void,
    private readonly edge: Cache | undefined = typeof caches !== "undefined" ? caches.default : undefined,
    private readonly now: () => number = Date.now,
  ) {}

  async search(
    category: Category,
    query: string,
    page: number,
    source: string,
    fetcher: () => Promise<CatalogItem[]>,
  ): Promise<Cached<SearchPayload>> {
    const key = searchKey(category, source, page, query);
    const edgeHit = await this.edgeGet<SearchPayload>(key);
    if (edgeHit) return { ...edgeHit, source: "edge" };

    const row = await this.db
      .prepare("SELECT results_json, fetched_at FROM search_cache WHERE key = ?")
      .bind(key)
      .first<{ results_json: string; fetched_at: number }>();
    const stored = row ? { value: { source, results: JSON.parse(row.results_json) as CatalogItem[] }, fetchedAt: row.fetched_at } : undefined;
    if (stored && this.age(stored.fetchedAt) < SEARCH_TTL_SECONDS) {
      this.edgePut(key, stored, SEARCH_TTL_SECONDS - this.age(stored.fetchedAt));
      return { ...stored, source: "d1" };
    }

    let results: CatalogItem[];
    try {
      results = await fetcher();
    } catch (e) {
      if (stored) return { ...stored, source: "stale" };
      throw e;
    }
    const fetchedAt = this.now();
    const value = { source, results };
    const statements = [
      this.db
        .prepare(
          `INSERT INTO search_cache (key, category, query, source, page, results_json, fetched_at) VALUES (?, ?, ?, ?, ?, ?, ?)
           ON CONFLICT(key) DO UPDATE SET results_json = excluded.results_json, fetched_at = excluded.fetched_at`,
        )
        .bind(key, category, normalizeQuery(query), source, page, JSON.stringify(results), fetchedAt),
      // Lightweight catalog rows, so opening a common item often needs no provider call when the
      // provider is down, and Photon (no lookup endpoint) has details at all. Full rows are never downgraded.
      ...results.slice(0, CATALOG_ROWS_PER_SEARCH).map((item) =>
        this.db
          .prepare(
            `INSERT INTO catalog_item (source, external_id, category, normalized_json, detail_level, fetched_at) VALUES (?, ?, ?, ?, 'search', ?)
             ON CONFLICT(source, external_id) DO UPDATE SET normalized_json = excluded.normalized_json, fetched_at = excluded.fetched_at
             WHERE catalog_item.detail_level = 'search'`,
          )
          .bind(item.source, item.externalId, item.category, JSON.stringify(item), fetchedAt),
      ),
    ];
    await this.db.batch(statements);
    this.edgePut(key, { value, fetchedAt }, SEARCH_TTL_SECONDS);
    return { value, fetchedAt, source: "miss" };
  }

  /**
   * [fetcher] is undefined for providers without a lookup endpoint; then any catalog row is served.
   * Returns undefined when neither the caches nor the provider know the item.
   */
  async item(
    source: string,
    externalId: string,
    fetcher: (() => Promise<CatalogItem | undefined>) | undefined,
  ): Promise<Cached<CatalogItem> | undefined> {
    const key = `item:v1:${source}:${externalId}`;
    const edgeHit = await this.edgeGet<CatalogItem>(key);
    if (edgeHit) return { ...edgeHit, source: "edge" };

    const row = await this.db
      .prepare("SELECT normalized_json, detail_level, fetched_at FROM catalog_item WHERE source = ? AND external_id = ?")
      .bind(source, externalId)
      .first<{ normalized_json: string; detail_level: string; fetched_at: number }>();
    const stored = row ? { value: JSON.parse(row.normalized_json) as CatalogItem, fetchedAt: row.fetched_at } : undefined;
    const fresh = row && row.detail_level === "full" && this.age(row.fetched_at) < ITEM_TTL_SECONDS;
    if (stored && (fresh || !fetcher)) {
      this.edgePut(key, stored, fresh ? ITEM_TTL_SECONDS - this.age(stored.fetchedAt) : SEARCH_TTL_SECONDS);
      return { ...stored, source: "d1" };
    }
    if (!fetcher) return undefined;

    let value: CatalogItem | undefined;
    try {
      value = await fetcher();
    } catch (e) {
      if (stored) return { ...stored, source: "stale" };
      throw e;
    }
    if (!value) return stored ? { ...stored, source: "stale" } : undefined;
    const fetchedAt = this.now();
    await this.db
      .prepare(
        `INSERT INTO catalog_item (source, external_id, category, normalized_json, detail_level, fetched_at) VALUES (?, ?, ?, ?, 'full', ?)
         ON CONFLICT(source, external_id) DO UPDATE SET category = excluded.category, normalized_json = excluded.normalized_json,
           detail_level = 'full', fetched_at = excluded.fetched_at`,
      )
      .bind(source, externalId, value.category, JSON.stringify(value), fetchedAt)
      .run();
    this.edgePut(key, { value, fetchedAt }, ITEM_TTL_SECONDS);
    return { value, fetchedAt, source: "miss" };
  }

  private age(fetchedAt: number): number {
    return Math.max(0, Math.floor((this.now() - fetchedAt) / 1000));
  }

  private edgeRequest(key: string): Request {
    return new Request(`${EDGE_ORIGIN}/${encodeURIComponent(key)}`);
  }

  private async edgeGet<T>(key: string): Promise<EdgeEnvelope<T> | undefined> {
    if (!this.edge) return undefined;
    try {
      const res = await this.edge.match(this.edgeRequest(key));
      return res ? ((await res.json()) as EdgeEnvelope<T>) : undefined;
    } catch {
      return undefined;
    }
  }

  private edgePut<T>(key: string, envelope: EdgeEnvelope<T>, ttlSeconds: number): void {
    if (!this.edge || ttlSeconds <= 0) return;
    const res = new Response(JSON.stringify(envelope), {
      headers: { "Content-Type": "application/json", "Cache-Control": `public, max-age=${ttlSeconds}` },
    });
    this.waitUntil(this.edge.put(this.edgeRequest(key), res).catch(() => undefined));
  }
}
