import { env } from "cloudflare:test";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { CatalogCache, ITEM_TTL_SECONDS, normalizeQuery, SEARCH_TTL_SECONDS } from "../src/cache";
import type { CatalogItem } from "../src/schema";

const item = (id: string, title = `Item ${id}`): CatalogItem => ({
  source: "tvmaze", externalId: id, category: "tv", title, metadata: {}, seasons: [],
});

/** In-memory stand-in for caches.default, so tests control edge hits and misses. */
class FakeEdge {
  store = new Map<string, Response>();
  async match(req: Request) { return this.store.get(req.url)?.clone(); }
  async put(req: Request, res: Response) { this.store.set(req.url, res); }
}

let now = 1_800_000_000_000;
let edge: FakeEdge;
const pending: Promise<unknown>[] = [];
const cache = () => new CatalogCache(env.DB, (p) => pending.push(p), edge as unknown as Cache, () => now);
const flush = () => Promise.all(pending.splice(0));

beforeEach(async () => {
  edge = new FakeEdge();
  await env.DB.batch([env.DB.prepare("DELETE FROM search_cache"), env.DB.prepare("DELETE FROM catalog_item")]);
});

describe("search cache order", () => {
  it("miss -> edge hit -> d1 hit (edge evicted) -> miss after TTL", async () => {
    const fetcher = vi.fn(async () => [item("1", "Severance"), item("2")]);
    const first = await cache().search("tv", "  Severance ", 1, "tvmaze", fetcher);
    await flush();
    expect(first.source).toBe("miss");
    expect(fetcher).toHaveBeenCalledTimes(1);

    // Same normalized query: served from the edge, no provider call.
    const second = await cache().search("tv", "severance", 1, "tvmaze", fetcher);
    expect(second.source).toBe("edge");
    expect(second.value.results.map((r) => r.title)).toEqual(["Severance", "Item 2"]);

    // Edge evicted (another data center): D1 answers and refills the edge.
    edge.store.clear();
    const third = await cache().search("tv", "SEVERANCE", 1, "tvmaze", fetcher);
    await flush();
    expect(third.source).toBe("d1");
    expect(edge.store.size).toBe(1);
    expect(fetcher).toHaveBeenCalledTimes(1);

    // Past the TTL the provider is asked again.
    edge.store.clear();
    now += (SEARCH_TTL_SECONDS + 1) * 1000;
    const fourth = await cache().search("tv", "severance", 1, "tvmaze", fetcher);
    expect(fourth.source).toBe("miss");
    expect(fetcher).toHaveBeenCalledTimes(2);
  });

  it("serves stale D1 results when the provider fails, and errors without them", async () => {
    await cache().search("tv", "andor", 1, "tvmaze", async () => [item("9", "Andor")]);
    edge.store.clear();
    now += (SEARCH_TTL_SECONDS + 60) * 1000;
    const stale = await cache().search("tv", "andor", 1, "tvmaze", async () => { throw new Error("down"); });
    expect(stale.source).toBe("stale");
    expect(stale.value.results[0]!.title).toBe("Andor");
    await expect(cache().search("tv", "never seen", 1, "tvmaze", async () => { throw new Error("down"); })).rejects.toThrow("down");
  });

  it("writes one search row plus lightweight catalog rows per miss", async () => {
    await cache().search("tv", "severance", 1, "tvmaze", async () => [item("1"), item("2"), item("3")]);
    const searches = await env.DB.prepare("SELECT COUNT(*) AS n FROM search_cache").first<{ n: number }>();
    const catalog = await env.DB.prepare("SELECT detail_level FROM catalog_item").all<{ detail_level: string }>();
    expect(searches!.n).toBe(1);
    expect(catalog.results.map((r) => r.detail_level)).toEqual(["search", "search", "search"]);
    expect(normalizeQuery("  Dune   Part TWO ")).toBe("dune part two");
  });
});

describe("item cache order", () => {
  it("miss -> edge -> d1 (full rows only) -> stale on error", async () => {
    // A search-level row is not enough for details: the provider is asked and the row upgraded to full.
    await cache().search("tv", "severance", 1, "tvmaze", async () => [item("44933", "Severance")]);
    const details = vi.fn(async () => ({ ...item("44933", "Severance"), description: "Office workers." }));
    const first = await cache().item("tvmaze", "44933", details);
    await flush();
    expect(first!.source).toBe("miss");
    expect(details).toHaveBeenCalledTimes(1);

    expect((await cache().item("tvmaze", "44933", details))!.source).toBe("edge");
    edge.store.clear();
    const fromD1 = await cache().item("tvmaze", "44933", details);
    expect(fromD1!.source).toBe("d1");
    expect(fromD1!.value.description).toBe("Office workers.");

    // A later search doesn't downgrade the full row.
    await cache().search("tv", "severance again", 1, "tvmaze", async () => [item("44933", "Severance (search)")]);
    const row = await env.DB.prepare("SELECT detail_level, normalized_json FROM catalog_item WHERE external_id = '44933'").first<{ detail_level: string; normalized_json: string }>();
    expect(row!.detail_level).toBe("full");
    expect(JSON.parse(row!.normalized_json).title).toBe("Severance");

    edge.store.clear();
    now += (ITEM_TTL_SECONDS + 1) * 1000;
    const stale = await cache().item("tvmaze", "44933", async () => { throw new Error("down"); });
    expect(stale!.source).toBe("stale");
    expect(details).toHaveBeenCalledTimes(1);
  });

  it("serves search rows for providers without a lookup endpoint", async () => {
    await cache().search("places", "eiffel", 1, "photon", async () => [{ ...item("W1", "Eiffel Tower"), source: "photon", category: "places" }]);
    edge.store.clear();
    const hit = await cache().item("photon", "W1", undefined);
    expect(hit!.source).toBe("d1");
    expect(await cache().item("photon", "W404", undefined)).toBeUndefined();
  });
});
