# Shelfie

Track everything you love in lists: movies, shows, anime, books, games, music and more.
It's a local-first app: Android and web are built from one Kotlin Multiplatform codebase, with a
small Cloudflare Worker backend.

> "Shelfie" is a working name. The name lives in two places:
> `app/gradle.properties` (`app.name`, plus `app.id` for the Android application id) and
> `backend/wrangler.toml` (`name`, `APP_NAME`). Kotlin code reads it from the generated
> `app.shelfie.config.AppConfig`.

## Layout

```
app/                     Kotlin Multiplatform + Compose Multiplatform (Gradle, version catalog)
  shared/                commonMain: models, SQLDelight DB, repositories, Ktor client, Koin, UI
    sqlite-worker/       SQLDelight web-worker driver backed by SQLite WASM + OPFS (web)
  androidApp/            Android application (Activity + Application)
  webApp/                wasmJs browser entry point
backend/                 Cloudflare Worker (TypeScript, Hono, Zod, D1, Workers static assets)
.github/workflows/ci.yml Android APK, wasm bundle, backend typecheck and tests
```

## Prerequisites

- **JDK 17+** (21 recommended). Android Studio's bundled JBR works:
  `export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"`
- **Android SDK** with platform `android-37` (set `ANDROID_HOME` or `app/local.properties` `sdk.dir=...`)
- **Node.js 22+** for the backend
- Xcode only if you want to compile the iOS targets (`iosArm64`, `iosSimulatorArm64`). There is no iOS app project yet.

## Android

```bash
cd app
./gradlew :androidApp:assembleDebug        # APK: androidApp/build/outputs/apk/debug/androidApp-debug.apk
./gradlew :androidApp:installDebug         # install on a running emulator/device
```

On Android 12+ the app uses dynamic color (Material You). On older versions it uses the brand scheme.
From the emulator, the app reaches the local Worker at `http://10.0.2.2:8787`.

All catalog search goes through the Shelfie Worker; the app never calls providers directly and
works without sign-in. Set `api.baseUrl` in `app/gradle.properties` to point at a deployed Worker;
left empty, Android uses `http://10.0.2.2:8787`, iOS `http://localhost:8787`, and the web app its own
origin. Search results and details are also kept in a local `remote_cache` table, so earlier
searches still show offline.

## Web (wasmJs)

```bash
cd app
./gradlew :webApp:wasmJsBrowserDevelopmentRun --continuous   # dev server on http://localhost:8080
./gradlew :webApp:wasmJsBrowserDistribution                  # production bundle: webApp/build/dist/wasmJs/productionExecutable
```

The web database is SQLite compiled to WebAssembly (`@sqlite.org/sqlite-wasm`). It runs in a Web
Worker and is stored in the Origin Private File System through the `opfs-sahpool` VFS, so no
COOP/COEP headers are needed. If OPFS is unavailable, it falls back to an in-memory DB.
The dev server proxies `/v1/*` and `/health` to `wrangler dev` on port 8787.

## Statuses and the timeline

Every item has one of four stored statuses: `planned`, `in_progress`, `completed`, `dropped`.
The labels depend on the category:

| category                  | planned      | in progress | completed | dropped |
|---------------------------|--------------|-------------|-----------|---------|
| movies, TV, anime         | Not started  | Watching    | Watched   | Dropped |
| books, manga              | Not started  | Reading     | Read      | Dropped |
| video and board games     | Not started  | Playing     | Played    | Dropped |
| podcasts, albums          | Not started  | Listening   | Listened  | Dropped |
| wines, beers              | Not tried    | —           | Tasted    | —       |
| places                    | Want to go   | —           | Visited   | —       |
| links                     | Unread       | —           | Read      | —       |

The labels are used in chips, filters, bulk status changes, the timeline and the rating sheet.
Dropped can be reached from any status, gets no rating prompt (a rating can still be set by hand) and
has its own outlined chip. List progress and counts leave dropped items out and show them separately
("5 items · 1 dropped"). In "sort by completion", dropped items come after completed ones.

Reaching a completed status opens a rating sheet. Each item has two timestamps:

- `started_at` is set the first time it goes in progress and is kept after that.
- `completed_at` is set on completion, overwritten if completed again, and cleared when it leaves
  completed.

Both can be corrected from the item screen with a date picker (no future dates). The **Timeline** tab
shows what you are in the middle of in a "Currently" carousel. Below it, completed items are grouped
by year (with a year switcher and a summary such as "2 · 1 movie · 1 wine · ★ 4.3 average") and by
month (sticky headers). Category chips filter the whole view, and dropped items never appear on it.

## Tests

```bash
cd app
./gradlew :shared:testAndroidHostTest       # repository tests (commonTest) on the JVM, in-memory SQLite
./gradlew :shared:iosSimulatorArm64Test     # the same tests on the iOS simulator (needs Xcode)
```

The JVM run also includes `MigrationTest`, which builds a schema-2 database and migrates it to 3.

## Backend (Cloudflare Worker, local only)

```bash
cd backend
npm install
npm run db:migrate:local      # apply migrations to the local D1 (Miniflare) database
npm run dev                   # wrangler dev --local  ->  http://localhost:8787
npx tsc --noEmit              # typecheck
npm test                      # Vitest inside the Workers runtime (@cloudflare/vitest-plugin)
```

Provider keys live only on the server. For local dev put them in `backend/.dev.vars` (git-ignored):

```
TMDB_KEY=...   # TMDB v3 API key or v4 read token (movies, TV). Without it, TV falls back to TVmaze.
RAWG_KEY=...   # RAWG key (video games)
```

In production they become Worker secrets (`wrangler secret put TMDB_KEY`). The app ships no keys.

Routes (all Zod-validated, JSON, CORS for GET):

- `GET /health` returns `{ status, app, time }`
- `GET /v1/categories` lists which categories have server search, the provider, and any notice
- `GET /v1/search?category=movies&q=dune&page=1` returns normalized `CatalogItem`s. Query 2 to 100
  characters (3 for places), page 1 to 10, 20 results per page.
- `GET /v1/items/:source/:externalId?category=tv` returns full details, including TV seasons and episodes (shown read-only; there is no episode tracking)
- Everything else is served from the built web app (Workers static assets, SPA fallback). Build it
  first with `./gradlew :webApp:wasmJsBrowserDistribution` so `wrangler dev` serves the UI too.

Providers: TMDB (movies, TV), TVmaze (TV fallback), RAWG (games), Open Library (books), AniList
(anime, manga), iTunes (albums, podcasts), Photon/OpenStreetMap (places). Board games stay manual for
now: the BoardGameGeek XML API needs a registered token. Wines, beers and links are manual.
Images are always the provider's URLs and are never stored.

Caching, in order: Workers Cache API (edge, per data center) -> D1 (`search_cache`, `catalog_item`)
-> provider. A miss writes D1 and the edge; if the provider fails, stale D1 data is served. Search
results stay fresh for 24 hours, item details for 7 days. Every response carries
`x-shelfie-cache: edge | d1 | miss | stale`.

Rate limiting: the Workers Rate Limiting binding is used if `SEARCH_LIMITER` is bound (see the
commented block in `wrangler.toml`). Cloudflare does not document it as part of the Free plan, so it
is off; until then, only the validation limits above apply.

Only Workers Free plan features are used: Workers, static assets, the Cache API and D1. There is no R2, KV or Queues.
`wrangler.toml` has a placeholder D1 `database_id`, and nothing is deployed yet.
Run `npm run cf-typegen` after editing `wrangler.toml` to regenerate `worker-configuration.d.ts`.

## Data model (sync-ready)

The tables are `folder`, `shelf_list`, `item`, `tag` and `item_tag`, plus the read-only provider
tables (`tv_season`, `tv_episode`) and `remote_cache`. Every write bumps `updated_at` and sets
`dirty = 1`, and deletes are tombstones.

The app schema is at version 3. Migrations are in `app/shared/src/commonMain/sqldelight/migrations/`:
`2.sqm` (2 -> 3) adds `item.started_at` and drops the old logbook table. On the web, the version is
tracked with `PRAGMA user_version`, so an existing OPFS database is migrated in place.
Every row has these columns:

| column       | purpose                                         |
|--------------|-------------------------------------------------|
| `id`         | UUIDv7 text primary key, generated on device    |
| `created_at` | epoch millis                                    |
| `updated_at` | epoch millis, used for last-write-wins          |
| `deleted`    | tombstone (soft delete)                         |
| `dirty`      | client only: changed since last sync            |

The D1 migration (`backend/migrations/0001_init.sql`) mirrors these tables with an added `user_id`
and a `server_version` pull cursor. D1 enforces the 13 categories and the four statuses
(`planned`, `in_progress`, `completed`, `dropped`) with `CHECK` constraints.
