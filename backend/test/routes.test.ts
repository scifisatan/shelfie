import { createExecutionContext, env, waitOnExecutionContext } from "cloudflare:test";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import app from "../src/index";
import { resetCooldowns } from "../src/providers";
import { SearchResponse } from "../src/schema";
import appleBooksSearch from "./fixtures/apple_books_search.json";
import kitsuAnime from "./fixtures/kitsu_search_anime.json";
import tvmazeSearch from "./fixtures/tvmaze_search.json";
import tvmazeShow from "./fixtures/tvmaze_show.json";
import { mockFetch } from "./helpers";

async function call(path: string, overrides: Partial<Env> = {}) {
  const ctx = createExecutionContext();
  const res = await app.fetch(new Request(`http://localhost${path}`), { ...env, ...overrides }, ctx);
  await waitOnExecutionContext(ctx);
  return res;
}

beforeEach(async () => {
  resetCooldowns();
  await env.DB.batch([env.DB.prepare("DELETE FROM search_cache"), env.DB.prepare("DELETE FROM catalog_item")]);
});
afterEach(() => vi.restoreAllMocks());

describe("routes", () => {
  it("never sees the real provider keys from .dev.vars", () => {
    expect((env as unknown as Env).TMDB_KEY).toBe("test-tmdb-key");
    expect((env as unknown as Env).RAWG_KEY).toBe("test-rawg-key");
  });

  it("GET /health", async () => {
    const res = await call("/health");
    expect(await res.json()).toMatchObject({ status: "ok", app: "Shelfie" });
  });

  it("validates search requests", async () => {
    const upstream = mockFetch(() => ({}));
    expect((await call("/v1/search?category=tv&q=a")).status).toBe(400); // min length 2
    expect((await call("/v1/search?category=nope&q=dune")).status).toBe(400);
    expect((await call("/v1/search?category=tv&q=dune&page=99")).status).toBe(400); // page cap
    expect((await call(`/v1/search?category=tv&q=${"x".repeat(101)}`)).status).toBe(400);
    expect((await call("/v1/search?category=places&q=ab")).status).toBe(400); // Photon needs 3
    expect((await call("/v1/search?category=wines&q=rioja")).status).toBe(503);
    expect((await call("/v1/search?category=movies&q=dune", { TMDB_KEY: "" })).status).toBe(503);
    expect(upstream).not.toHaveBeenCalled();
  });

  it("searches, then serves the repeat from cache with x-shelfie-cache", async () => {
    const upstream = mockFetch(() => tvmazeSearch);
    const first = await call("/v1/search?category=tv&q=Severance", { TMDB_KEY: "" });
    expect(first.status).toBe(200);
    expect(first.headers.get("x-shelfie-cache")).toBe("miss");
    const body = SearchResponse.parse(await first.json());
    expect(body).toMatchObject({ source: "tvmaze", sourceName: "TVmaze" });
    expect(body.notice).toContain("TMDB is not configured");
    expect(body.results[0]!.title).toBe("Severance");

    const repeat = await call("/v1/search?category=tv&q=%20severance%20", { TMDB_KEY: "" });
    expect(["edge", "d1"]).toContain(repeat.headers.get("x-shelfie-cache"));
    expect(upstream).toHaveBeenCalledTimes(1);
  });

  it("returns item details with seasons, and 404 for unknown sources", async () => {
    mockFetch(() => tvmazeShow);
    const res = await call("/v1/items/tvmaze/44933?category=tv");
    expect(res.status).toBe(200);
    const item = (await res.json()) as { seasons: unknown[]; title: string };
    expect(item.title).toBe("Severance");
    expect(item.seasons).toHaveLength(2);
    expect((await call("/v1/items/bgg/13")).status).toBe(404);
    expect((await call("/v1/items/tvmaze/..%2f..")).status).toBe(400);
    expect((await call("/v1/items/tvmaze/1?category=books")).status).toBe(400);
  });

  it("falls back to Kitsu when AniList blocks the Worker, then skips AniList for a while", async () => {
    const upstream = mockFetch((url) => (url.host === "graphql.anilist.co" ? { status: 403, body: "Forbidden" } : kitsuAnime));
    const res = await call("/v1/search?category=anime&q=sousou");
    expect(res.status).toBe(200);
    const body = SearchResponse.parse(await res.json());
    expect(body).toMatchObject({ source: "kitsu", sourceName: "Kitsu" });
    expect(body.notice).toContain("AniList is unavailable");
    expect(body.results[0]!.source).toBe("kitsu");

    await call("/v1/search?category=anime&q=dandadan");
    const hosts = upstream.mock.calls.map((c) => new URL(c[0] as string).host);
    expect(hosts).toEqual(["graphql.anilist.co", "kitsu.app", "kitsu.app"]);
  });

  it("falls back to Apple Books when Open Library is down", async () => {
    mockFetch((url) => (url.host === "openlibrary.org" ? { status: 521, body: "" } : appleBooksSearch));
    const res = await call("/v1/search?category=books&q=dune");
    expect(res.status).toBe(200);
    const body = SearchResponse.parse(await res.json());
    expect(body).toMatchObject({ source: "applebooks", sourceName: "Apple Books" });
    expect(body.results[0]!.title).toBe("Dune");
  });

  it("does not fall back on client errors", async () => {
    const upstream = mockFetch(() => ({ status: 400, body: "{}" }));
    expect((await call("/v1/search?category=anime&q=mushishi")).status).toBe(502);
    expect(upstream).toHaveBeenCalledTimes(1);
  });

  it("proxies Kitsu cover images with CORS for the web app, and nothing else", async () => {
    const upstream = mockFetch(() => ({ body: "JPEGDATA", contentType: "image/jpeg" }));
    const cover = encodeURIComponent("https://media.kitsu.app/anime/poster_images/12/large.jpg");
    const res = await call(`/v1/img?url=${cover}`);
    expect(res.status).toBe(200);
    expect(res.headers.get("Content-Type")).toBe("image/jpeg");
    expect(res.headers.get("Access-Control-Allow-Origin")).toBe("*");
    expect(await res.text()).toBe("JPEGDATA");
    expect(String(upstream.mock.calls[0]![0])).toBe("https://media.kitsu.app/anime/poster_images/12/large.jpg");

    expect((await call(`/v1/img?url=${encodeURIComponent("https://evil.example/x.jpg")}`)).status).toBe(403);
    expect((await call(`/v1/img?url=${encodeURIComponent("http://media.kitsu.app/x.jpg")}`)).status).toBe(400);
    expect((await call("/v1/img?url=nope")).status).toBe(400);
    expect(upstream).toHaveBeenCalledTimes(1);
  });

  it("refuses non-image responses from the image proxy", async () => {
    mockFetch(() => ({ body: "<html>", contentType: "text/html" }));
    const res = await call(`/v1/img?url=${encodeURIComponent("https://media.kitsu.app/manga/poster_images/8/large.jpg")}`);
    expect(res.status).toBe(415);
  });

  it("maps provider failures to 502 when nothing is cached", async () => {
    mockFetch(() => ({ status: 500, body: "boom" }));
    const res = await call("/v1/search?category=anime&q=frieren");
    expect(res.status).toBe(502);
  });

  it("lists categories with their provider", async () => {
    const res = await call("/v1/categories", { RAWG_KEY: "" });
    const { categories } = (await res.json()) as { categories: { category: string; searchable: boolean; source?: string }[] };
    const by = Object.fromEntries(categories.map((c) => [c.category, c]));
    expect(by.books).toMatchObject({ searchable: true, source: "openlibrary" });
    expect(by.games!.searchable).toBe(false);
    expect(by.board_games!.searchable).toBe(false);
  });

  it("the old token and proxy routes are gone", async () => {
    expect((await call("/v1/tokens/tmdb")).status).toBe(404);
    expect((await call("/v1/proxy/rawg/api/games")).status).toBe(404);
  });
});
