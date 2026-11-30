import { afterEach, describe, expect, it, vi } from "vitest";
import { aniList } from "../src/providers/anilist";
import { appleBooks } from "../src/providers/applebooks";
import { jikan } from "../src/providers/jikan";
import { kitsu } from "../src/providers/kitsu";
import { selectProvider } from "../src/providers";
import { iTunes } from "../src/providers/itunes";
import { openLibrary } from "../src/providers/openlibrary";
import { photon } from "../src/providers/photon";
import { rawg } from "../src/providers/rawg";
import { tmdb } from "../src/providers/tmdb";
import { tvMaze } from "../src/providers/tvmaze";
import { createContext, isOutage, ProviderError } from "../src/providers/types";
import { CatalogItem } from "../src/schema";
import { markdownToText, plainText, yearOf } from "../src/text";
import anilistDetails from "./fixtures/anilist_details.json";
import anilistSearch from "./fixtures/anilist_search.json";
import appleBooksSearch from "./fixtures/apple_books_search.json";
import jikanManga from "./fixtures/jikan_search_manga.json";
import kitsuAnime from "./fixtures/kitsu_search_anime.json";
import kitsuManga from "./fixtures/kitsu_search_manga.json";
import itunesAlbums from "./fixtures/itunes_albums.json";
import itunesPodcasts from "./fixtures/itunes_podcasts.json";
import olRedirect from "./fixtures/open_library_redirect.json";
import olSearch from "./fixtures/open_library_search.json";
import olWork from "./fixtures/open_library_work.json";
import photonFixture from "./fixtures/photon.json";
import rawgGame from "./fixtures/rawg_game.json";
import rawgSearch from "./fixtures/rawg_search.json";
import tmdbMovie from "./fixtures/tmdb_movie.json";
import tmdbSearchMovie from "./fixtures/tmdb_search_movie.json";
import tmdbSearchTv from "./fixtures/tmdb_search_tv.json";
import tmdbTv from "./fixtures/tmdb_tv.json";
import tmdbTvSeasons from "./fixtures/tmdb_tv_seasons.json";
import tvmazeSearch from "./fixtures/tvmaze_search.json";
import tvmazeShow from "./fixtures/tvmaze_show.json";
import { mockFetch, testEnv } from "./helpers";

afterEach(() => vi.restoreAllMocks());
const ctx = (overrides = {}) => createContext(testEnv(overrides));
/** Every adapter result must match the shared schema the app mirrors. */
const valid = (items: unknown[]) => items.forEach((i) => CatalogItem.parse(i));

describe("Open Library", () => {
  it("parses search and follows work redirects in details", async () => {
    const calls = mockFetch((url) => {
      if (url.pathname === "/search.json") return olSearch;
      if (url.pathname === "/works/OL893415W.json") return olRedirect;
      if (url.pathname === "/works/OL893414W.json") return olWork;
      throw new Error(`unexpected ${url}`);
    });
    const hits = await openLibrary.search(ctx(), "dune", "books", 1);
    valid(hits);
    expect(hits[0]).toMatchObject({
      externalId: "OL893414W", title: "Dune", creator: "Frank Herbert", year: 1965,
      imageUrl: "https://covers.openlibrary.org/b/id/11481354-L.jpg", metadata: { pageCount: 592 },
    });
    expect(hits[0]!.metadata.genres!.some((g) => g.includes(":"))).toBe(false);
    expect(new Headers(calls.mock.calls[0]![1]!.headers).get("User-Agent")).toBe("Shelfie/0.2.0 (+https://shelfie.abi-stha-129.workers.dev)");

    const d = await openLibrary.details(ctx(), "OL893415W", "books");
    expect(d!.externalId).toBe("OL893414W");
    expect(d!.description).toMatch(/^Set on the desert planet Arrakis/);
    const lastUrl = new URL(calls.mock.calls.at(-1)![0] as string);
    expect(lastUrl.searchParams.get("q")).toBe("key:/works/OL893414W");
  });
});

describe("AniList", () => {
  it("parses search and details", async () => {
    const calls = mockFetch((_url, init) => (String(init.body).includes("Page(page") ? anilistSearch : anilistDetails));
    const hits = await aniList.search(ctx(), "frieren", "anime", 1);
    valid(hits);
    expect(hits[0]).toMatchObject({
      externalId: "154587", title: "Frieren: Beyond Journey’s End", creator: "MADHOUSE", year: 2023,
      metadata: { episodeCount: 28, format: "TV series" },
    });
    expect(hits[1]!.title).toBe("Sousou no Frieren 3rd Season");
    expect(JSON.parse(String(calls.mock.calls[0]![1]!.body)).variables).toMatchObject({ type: "ANIME", page: 1 });

    const d = await aniList.details(ctx(), "154587", "anime");
    expect(d!.metadata).toMatchObject({ providerRating: 9, runtimeMinutes: 24, genres: ["Adventure", "Drama", "Fantasy"] });
    expect(d!.description).not.toContain("<br>");
  });
});

describe("TVmaze", () => {
  it("parses search and seasons with episodes", async () => {
    const calls = mockFetch((url) => (url.pathname === "/search/shows" ? tvmazeSearch : tvmazeShow));
    const hit = (await tvMaze.search(ctx(), "severance", "tv", 1))[0]!;
    expect(hit).toMatchObject({ externalId: "44933", year: 2022, creator: "Apple TV" });
    expect(await tvMaze.search(ctx(), "severance", "tv", 2)).toEqual([]);

    const d = (await tvMaze.details(ctx(), "44933", "tv"))!;
    valid([d]);
    expect(String(calls.mock.calls.at(-1)![0])).toContain("embed[]=seasons&embed[]=episodes");
    expect(d.seasons.map((s) => s.episodes.length)).toEqual([3, 2]); // the unnumbered special is skipped
    expect(d.seasons[0]!.episodes[0]!.title).toBe("Good News About Hell");
    expect(d.metadata.seasonCount).toBe(2);
  });
});

describe("iTunes", () => {
  it("parses albums and podcasts served as text/javascript", async () => {
    mockFetch((url) => ({
      body: url.searchParams.get("entity") === "podcast" ? itunesPodcasts : itunesAlbums,
      contentType: "text/javascript; charset=utf-8",
    }));
    const album = (await iTunes.search(ctx(), "rumours", "albums", 1))[0]!;
    expect(album).toMatchObject({
      externalId: "594061854", title: "Rumours", creator: "Fleetwood Mac", year: 1977,
      link: "https://music.apple.com/us/album/rumours/594061854", metadata: { trackCount: 11 },
    });
    expect(album.imageUrl).toMatch(/\/600x600bb\.jpg$/);
    const podcast = (await iTunes.search(ctx(), "serial", "podcasts", 1))[0]!;
    expect(podcast).toMatchObject({ category: "podcasts", title: "Serial", metadata: { episodeCount: 128 } });
    expect(podcast.metadata.trackCount).toBeUndefined();
  });
});

describe("Photon", () => {
  it("parses places and asks for few results", async () => {
    const calls = mockFetch(() => photonFixture);
    const places = await photon.search(ctx(), "eiffel tower", "places", 1);
    valid(places);
    expect(places[0]).toMatchObject({
      externalId: "W909515324", title: "Eiffel Tower", creator: "Hanover, United States",
      link: "https://www.openstreetmap.org/way/909515324", metadata: { latitude: 37.8399146 },
    });
    expect(new URL(calls.mock.calls[0]![0] as string).searchParams.get("limit")).toBe("10");
    expect(photon.minQueryLength).toBe(3);
  });
});

describe("TMDB", () => {
  it("searches movies and fetches details with a v3 key", async () => {
    const calls = mockFetch((url) => (url.pathname.startsWith("/3/search") ? tmdbSearchMovie : tmdbMovie));
    const hits = await tmdb.search(ctx(), "dune", "movies", 2);
    valid(hits);
    expect(hits[0]).toMatchObject({ externalId: "438631", year: 2021, imageUrl: "https://image.tmdb.org/t/p/w500/d5NXSklXo0qyIYkgV94XAgMIckC.jpg" });
    expect(hits[1]!.metadata.providerRating).toBeUndefined();
    const searchUrl = new URL(calls.mock.calls[0]![0] as string);
    expect(searchUrl.searchParams.get("api_key")).toBe("test-tmdb-key");
    expect(searchUrl.searchParams.get("page")).toBe("2");

    const m = (await tmdb.details(ctx(), "438631", "movies"))!;
    expect(m).toMatchObject({ creator: "Denis Villeneuve", description: "Paul Atreides & family travel to Arrakis." });
    expect(m.metadata).toMatchObject({ runtimeMinutes: 155, providerRating: 7.8, watchProviders: ["Max"] });
  });

  it("uses a Bearer header for v4 tokens and appends seasons for TV", async () => {
    const calls = mockFetch((url) => {
      if (url.pathname.startsWith("/3/search")) return tmdbSearchTv;
      return (url.searchParams.get("append_to_response") ?? "").startsWith("season/") ? tmdbTvSeasons : tmdbTv;
    });
    const c = ctx({ TMDB_KEY: "eyJ-test-token" });
    await tmdb.search(c, "severance", "tv", 1);
    const first = calls.mock.calls[0]!;
    expect(new Headers(first[1]!.headers).get("Authorization")).toBe("Bearer eyJ-test-token");
    expect(new URL(first[0] as string).searchParams.has("api_key")).toBe(false);

    const tv = (await tmdb.details(c, "95396", "tv"))!;
    valid([tv]);
    expect(new URL(calls.mock.calls.at(-1)![0] as string).searchParams.get("append_to_response")).toBe("season/1,season/2");
    expect(tv).toMatchObject({ creator: "Dan Erickson", metadata: { network: "Apple TV+", seasonCount: 2, episodeCount: 19 } });
    expect(tv.seasons.map((s) => s.episodes.length)).toEqual([2, 1]);
  });

  it("is unavailable without a key, and TV falls back to TVmaze", async () => {
    const calls = mockFetch(() => ({}));
    const noKey = ctx({ TMDB_KEY: "" });
    await expect(tmdb.search(noKey, "dune", "movies", 1)).rejects.toBeInstanceOf(ProviderError);
    expect(calls).not.toHaveBeenCalled();
    expect(selectProvider("tv", testEnv({ TMDB_KEY: "" })).provider?.id).toBe("tvmaze");
    expect(selectProvider("tv", testEnv()).provider?.id).toBe("tmdb");
    expect(selectProvider("movies", testEnv({ TMDB_KEY: " " })).provider).toBeUndefined();
    expect(selectProvider("board_games", testEnv()).notice).toContain("BoardGameGeek");
    expect(selectProvider("wines", testEnv()).provider).toBeUndefined();
  });
});

describe("RAWG", () => {
  it("parses search and details", async () => {
    const calls = mockFetch((url) => (url.pathname === "/api/games" ? rawgSearch : rawgGame));
    const games = await rawg.search(ctx(), "hades", "games", 1);
    valid(games);
    expect(games[0]!.metadata).toMatchObject({ providerRating: 8.8, platforms: ["PC", "Nintendo Switch"], extras: { Metacritic: "93" } });
    expect(new URL(calls.mock.calls[0]![0] as string).searchParams.get("key")).toBe("test-rawg-key");
    const g = (await rawg.details(ctx(), "274755", "games"))!;
    expect(g).toMatchObject({ creator: "Supergiant Games", description: "Defy the god of the dead.", metadata: { extras: { Publisher: "Supergiant Games" } } });
  });
});

describe("text helpers", () => {
  it("strips HTML and parses years", () => {
    expect(plainText("<p>One<br/>Two &amp; three</p>")).toBe("One\nTwo & three");
    expect(plainText("<p> </p>")).toBeUndefined();
    expect(yearOf("2022-02-18T12:00:00Z")).toBe(2022);
  });

  it("turns Open Library Markdown into plain text", () => {
    const md = "**From the *New York Times* bestselling author**, a [novel](https://x.test) of _labyrinths_.\r\n\r\n----------\r\n([source][1])\r\n\r\n[1]: https://example.test/piranesi";
    expect(markdownToText(md)).toBe("From the New York Times bestselling author, a novel of labyrinths.");
    expect(markdownToText("snake_case_name stays")).toBe("snake_case_name stays");
  });
});

describe("Kitsu (AniList fallback)", () => {
  it("parses anime and manga search with JSON:API headers", async () => {
    const calls = mockFetch((url) => (url.pathname.endsWith("/manga") ? kitsuManga : kitsuAnime));
    const anime = await kitsu.search(ctx(), "frieren", "anime", 2);
    valid(anime);
    expect(anime[0]).toMatchObject({
      source: "kitsu", externalId: "46474", category: "anime", title: "Frieren: Beyond Journey’s End", year: 2023,
      metadata: { episodeCount: 28, runtimeMinutes: 24, format: "TV series", status: "Finished", providerRating: 8.9 },
    });
    const url = new URL(calls.mock.calls[0]![0] as string);
    expect(url.searchParams.get("filter[text]")).toBe("frieren");
    expect(url.searchParams.get("page[offset]")).toBe("20");
    expect(new Headers(calls.mock.calls[0]![1]!.headers).get("Accept")).toBe("application/vnd.api+json");

    const manga = await kitsu.search(ctx(), "berserk", "manga", 1);
    valid(manga);
    expect(manga[0]).toMatchObject({ category: "manga", title: "Berserk", creator: "Kentarou Miura", year: 1989 });
    expect(await kitsu.details(ctx(), "../x", "anime")).toBeUndefined();
  });
});

describe("Jikan (last anime/manga fallback)", () => {
  it("parses manga search", async () => {
    const calls = mockFetch(() => jikanManga);
    const hits = await jikan.search(ctx(), "berserk", "manga", 2);
    valid(hits);
    expect(hits[0]).toMatchObject({
      source: "jikan", externalId: "2", category: "manga", title: "Berserk", creator: "Kentarou Miura", year: 1989,
      metadata: { providerRating: 9.5, status: "Releasing", format: "Manga", genres: ["Action", "Adventure"] },
    });
    const url = new URL(calls.mock.calls[0]![0] as string);
    expect(url.pathname).toBe("/v4/manga");
    expect(url.searchParams.get("page")).toBe("2");
  });
});

describe("Apple Books (Open Library fallback)", () => {
  it("parses ebook search", async () => {
    mockFetch(() => appleBooksSearch);
    const hits = await appleBooks.search(ctx(), "dune", "books", 1);
    valid(hits);
    expect(hits[0]).toMatchObject({ source: "applebooks", externalId: "597944491", category: "books", title: "Dune", creator: "Frank Herbert", year: 1975 });
    expect(hits[0]!.imageUrl).toMatch(/600x600bb\.jpg$/);
    expect(hits[0]!.metadata.genres).not.toContain("Books");
  });
});

describe("isOutage", () => {
  it("treats blocks, rate limits, server errors and network failures as outages", () => {
    for (const s of [403, 429, 500, 521, undefined]) expect(isOutage(new ProviderError("x", s))).toBe(true);
    for (const s of [400, 404]) expect(isOutage(new ProviderError("x", s))).toBe(false);
    expect(isOutage(new Error("bug"))).toBe(false);
  });
});
