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
adb install -r androidApp/build/outputs/apk/debug/androidApp-debug.apk   # or install the APK by hand
```

`app/local.properties` (git-ignored) holds machine-specific settings:

```
sdk.dir=/Users/you/Library/Android/sdk
google.webClientId=1234-abc.apps.googleusercontent.com   # Google *web* client ID; empty = sign-in button disabled
```

On a physical phone, `10.0.2.2` doesn't reach your Mac: set `api.baseUrl=http://<your-mac-LAN-IP>:8787`
in `app/gradle.properties` and run the Worker with `npx wrangler dev --local --ip 0.0.0.0`
(or use `adb reverse tcp:8787 tcp:8787` with `api.baseUrl=http://localhost:8787`).
Google sign-in on Android also needs an **Android** OAuth client in Google Cloud for package `app.shelfie`
with the debug keystore's SHA-1.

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

The JVM run also includes `MigrationTest` (2 -> 3 and 3 -> 4) and `SyncEngineTest` (two devices, fake server).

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
TMDB_KEY=...                  # TMDB v3 API key or v4 read token (movies, TV). Without it, TV falls back to TVmaze.
RAWG_KEY=...                  # RAWG key (video games)
GOOGLE_WEB_CLIENT_ID=...      # Google OAuth *web* client ID (also the audience of Android ID tokens)
GOOGLE_WEB_CLIENT_SECRET=...  # its secret (web redirect flow only)
AUTH_SECRET=...               # random, signs the OAuth state cookie: `openssl rand -base64 32`
ENVIRONMENT=dev               # enables the fake dev sign-in (POST /v1/auth/dev); never set in production
```

Every key is optional: without the Google values sign-in is disabled (the app says so) and
everything else works. The web client in Google Cloud needs the authorized origin
`http://localhost:8787` and the redirect URI `http://localhost:8787/v1/auth/callback/google`.

Local D1: `npm run db:migrate:local` applies `migrations/0001`-`0004`. The M4 schema edited 0001/0002
in place (nothing was ever deployed), so if your local D1 predates M4, reset it first:
`rm -rf .wrangler/state/v3/d1` and migrate again.

In production they become Worker secrets (`wrangler secret put TMDB_KEY`). The app ships no keys.

Routes (all Zod-validated, JSON, CORS for GET):

- `GET /health` returns `{ status, app, time }`
- `GET /v1/categories` lists which categories have server search, the provider, and any notice
- `GET /v1/search?category=movies&q=dune&page=1` returns normalized `CatalogItem`s. Query 2 to 100
  characters (3 for places), page 1 to 10, 20 results per page.
- `GET /v1/items/:source/:externalId?category=tv` returns full details, including TV seasons and episodes (shown read-only; there is no episode tracking)
- `GET /v1/auth/config` says which sign-in methods are configured: `{ googleWeb, googleToken, dev }`
- `GET /v1/auth/google/start` -> Google (PKCE) -> `GET /v1/auth/callback/google` sets the `shelfie_session` cookie (web)
- `POST /v1/auth/google/token { idToken }` returns `{ token, user }` (Android; token sent as `Authorization: Bearer`)
- `POST /v1/auth/dev { email }` fake sign-in, only when `ENVIRONMENT=dev`
- `GET /v1/me`, `POST /v1/auth/signout`, `DELETE /v1/account` (removes the user, sessions and all synced rows)
- `GET /v1/preview?url=` link preview for the share sheet: `{ url, title, description, imageUrl, siteName, match? }`.
  `match` names the catalog item for TMDB, Open Library, RAWG, AniList, TVmaze and Apple Music/Podcasts pages.
  SSRF guards: http(s) and default ports only, no IP literals or local host names, redirects re-checked
  (max 3), 5 s timeout, 512 KB read. Cached a day in the edge cache.
- `POST /v1/public-lists { listId, showNotes, showRatings, showStatuses }` publishes a synced list (or updates
  its options) and returns `{ listId, slug, url, options }`; `GET /v1/public-lists` lists mine;
  `DELETE /v1/public-lists/:listId` makes it private again (signed in)
- `PUT /v1/public-lists/:listId/og` uploads the list's preview card (JPEG/PNG, max 500 KB; owner only, list must be published)
- `GET /l/:slug` the public page (server-rendered HTML, see "Public lists"); `GET /l/:slug/og.jpg` its preview card
- `POST /v1/sync { cursor, changes }` returns `{ changes, cursor, hasMore, accepted }` (see below)
- Everything else is served from the built web app (Workers static assets, SPA fallback). Build it
  first with `./gradlew :webApp:wasmJsBrowserDistribution` so `wrangler dev` serves the UI too.

Providers: TMDB (movies, TV), TVmaze (TV fallback), RAWG (games), Open Library (books; Apple Books
fallback), AniList (anime, manga; Kitsu then Jikan/MyAnimeList fallbacks), iTunes (albums, podcasts),
Photon/OpenStreetMap (places). When a provider is blocked, rate limited or down (401/403/408/429/5xx,
timeout), search tries the next one for the category and skips the failed one for 5 minutes. Board games stay manual for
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

## Architecture decision: the Worker is the only provider gateway

Every category (movies, TV, games, books, anime, music, podcasts, places, and later ones such as
Spotify, Apple Music or Google Places) is searched through the Worker. The app never calls a
provider directly, and there is no direct-to-provider fallback. Reasons:

- Most good providers need secrets that can't ship in an app (Spotify client secret, Apple Music
  signed developer token, Google Places billing key, TMDB, RAWG, BoardGameGeek).
- Keyless providers (OpenStreetMap/Photon, MusicBrainz) expect light, cached traffic; one caching
  server respects that, many devices calling directly would not.
- One normalization layer (`CatalogItem`) for all platforms, and providers can be swapped or added
  without an app update.
- Shared caching (edge + D1) keeps quota and cost down.

Working without the backend means: all user data (lists, items, notes, ratings, timeline, tags) is
on the device and works offline and signed out; past searches and details are cached on the device
(`remote_cache`); manual add works in every category. Only searching for new items needs the Worker.
Current choices: music via iTunes Search (free, no key; Spotify can be added server-side later),
places via Photon/OSM (Google Places only if quality demands it and the cost is accepted).

## Google sign-in and sync (M4)

Sign-in is optional; the app works fully signed out. Auth is hand-rolled on WebCrypto + D1 (no auth
library: Better Auth bundled to ~770 KB and used too much CPU for the Free plan's 10 ms).

- **Web:** "Sign in with Google" leaves the page for `/v1/auth/google/start`; the Worker exchanges the
  code, verifies the ID token and sets an HttpOnly `shelfie_session` cookie. The web app is served by
  the same Worker, so it's same-origin.
- **Android:** Credential Manager returns a Google ID token (audience = the web client ID), which is
  posted to `/v1/auth/google/token`. The session token is stored AES-GCM encrypted with an Android
  Keystore key. iOS keeps it in memory only (no iOS app yet).
- ID tokens are checked against Google's JWKS (RS256, issuer, expiry, audience). Sessions are random
  32-byte tokens; only their SHA-256 is stored (`auth_session`), valid 180 days.

Sync (`app/shared/.../data/sync/SyncEngine.kt`, `backend/src/sync.ts`):

- Synced: folders, lists, items, tags, item-tags. Not synced: TV seasons/episodes and caches.
- Each row carries a hybrid logical clock `hlc` ("millis-counter-node"). SQLite triggers
  (`Sync.sq`) stamp it on every local write; per row, the newest `hlc` wins on device and server.
  Deletes are tombstones, so a later delete beats an earlier edit (and vice versa).
- A sync pushes up to 500 dirty rows, clears `dirty` on rows that didn't change meanwhile, applies
  newer remote rows with `dirty = 0`, and repeats until caught up (pulls are paged by `server_version`).
- Runs on app start/foreground, ~5 s after local edits, after sign-in, and on "Sync now" (Settings).
- First sign-in uploads everything on the device; a second device merges its own data with the account.
- Sign-out asks whether to keep the data on the device or remove it. "Delete account" removes the
  server copy and keeps local data.
- Server cost per sync: one counter update + one `INSERT ... SELECT FROM json_each(?)` per table (push),
  one batch of five SELECTs (pull). Payloads are capped (1 MB, 500 rows).

**Status.** Built and compiling: backend auth + sync (39 Vitest tests: LWW, tombstones, user
isolation, paging, JWKS-mocked token checks); client sync engine (10 JVM tests with two devices and
a fake server: convergence, offline edits, conflicts, delete vs edit, in-flight edits, paging, merge
on sign-in) and the 3 -> 4 migration test. **Not yet tried end to end:** real Google sign-in on web
or Android, the Settings screen in a running app, and two real clients syncing through `wrangler dev`.

**Known gaps.** iOS token isn't persisted. Tags with the same name created on two devices stay two
tags. Old Open Library descriptions cached before the Markdown fix stay until refreshed (D1 cache: 7
days). Sync errors are shown as text in Settings, without retry backoff. Signing in to a different
account with "keep data" merges this device's lists into that account.

## Extras (M5)

- **Share into Shelfie (Android):** share a link or text from any app and pick "Shelfie". A sheet shows
  a preview (from `/v1/preview`), an optional note, and the lists (or "New list"). Provider pages
  (TMDB, Open Library, RAWG, AniList, TVmaze, Apple Music/Podcasts) are saved as full catalog items;
  anything else is saved as a Link item with the page title, image and site.
- **App lock (Android):** Settings → Privacy → App lock. Fingerprint/face or the device PIN, asked on
  start and whenever the app comes back from the background (also covers the share sheet). Needs a
  screen lock on the device. Hidden on the web.
- **Backup:** Settings → Your data → Export backup saves a versioned JSON file
  (`{"format":"shelfie-backup","version":1,...}`: folders, lists, items, tags, item-tags; no deleted rows,
  caches or TV seasons). Restore merges by id: missing rows are added, rows edited later in the
  backup replace older ones, nothing is removed. Restored rows sync if signed in. Android uses the
  system file picker; the web downloads/uploads the file.
- **Share as image (Android):** a list's ⋮ menu → "Share as image", or the share icon on an item. A card
  with covers, title and counts is previewed, then rendered to PNG and shared via the share sheet (a
  FileProvider over the cache folder). Not offered on the web.

**Status.** All of M5 compiles (Android APK, web bundle, backend typecheck) but was not run or tested.
Not checked: the iOS targets. Known gaps: the lock doesn't hide the app's thumbnail in Recents; link
previews of sites that block bots return only the URL; restoring doesn't bring back TV seasons until
an item's details are refreshed.

**Backend changed:** the Worker has the new `/v1/preview` route, so run `npx wrangler deploy` (in `backend/`)
to update the deployed Worker. No new D1 migration in M5 (M4 added
`0004_auth_sync.sql`; if the deployed D1 predates M4, apply migrations with
`npx wrangler d1 migrations apply shelfie --remote`).

## Public lists (M6)

A signed-in user can publish a list: list ⋮ → **Publish to web**. Options: show statuses (on), show
ratings (on), show notes (off). The app syncs first, then the Worker issues an unguessable 10-character
link, `https://<worker>/l/<slug>`. The sheet shows the link with **Copy link** and **Share** (Android share
sheet; the Web Share API where the browser has it), lets you change options, and **Make private**
turns the link off at once. Publishing again later gives a new link. A globe icon in the list's top bar
marks a public list.

The page is plain server-rendered HTML from the Worker (not the wasm app; no JavaScript): it's built
live from the owner's synced rows (non-deleted items), shows the owner's first name and avatar, a cover
grid, and per item the cover, title, creator, year, status and rating as allowed. It follows the system
light/dark setting and has Open Graph/Twitter tags (title, "N items", first cover as the image), so links
unfurl in chat apps. All user text is HTML-escaped and a strict Content-Security-Policy is sent.
Pages are cached for 60 s at the edge; the publish row is checked on every request, so making a list
private takes effect immediately, and option changes skip the cache. Pages carry
`<meta name="robots" content="noindex">` and `X-Robots-Tag: noindex`: remove both in
`backend/src/publicLists.ts` / `index.ts` to let search engines index public lists.

**Preview card (og:image).** Chat apps show a 1200×630 card with the list title, "by <first name> on
Shelfie", the item count and a fan of up to five covers. The Workers Free plan's 10 ms CPU limit rules
out rendering images on the Worker, so the app draws it (`ui/share/OgCardRenderer.kt`, an offscreen
Compose canvas, Android and web) and uploads a ~100 KB JPEG on publish and a few seconds after the
list's title or items change. The Worker stores it in D1 (`public_list_og`, migration `0006`) and serves
it at `/l/<slug>/og.jpg`; the page links it as `?v=<updated_at>` so chat apps fetch the new one. Before a
card exists, the first item's cover is used. This is the only image we store: our own generated card,
never item covers.

"Share as image" is mobile-only (hidden on the web).

Deleting the account deletes its public links and cards. Data: D1 tables `public_list` (migration
`0005`) and `public_list_og` (`0006`).

**Status.** Compiles (Android APK, web bundle, backend typecheck); not run or tested.

**To ship it** (backend changed, new migration), from `backend/`:

```
npx wrangler d1 migrations apply shelfie --remote   # applies pending migrations (0006_public_list_og.sql)
npx wrangler deploy                                 # also picks up the /l/* route in wrangler.toml
```

## Data model (sync-ready)

The tables are `folder`, `shelf_list`, `item`, `tag` and `item_tag`, plus the read-only provider
tables (`tv_season`, `tv_episode`) and `remote_cache`. Every write bumps `updated_at` and sets
`dirty = 1`, and deletes are tombstones.

The app schema is at version 4. Migrations are in `app/shared/src/commonMain/sqldelight/migrations/`:
`2.sqm` (2 -> 3) adds `item.started_at` and drops the old logbook table; `3.sqm` (3 -> 4) adds the
`hlc` column, the clock/sync tables and triggers, and re-keys item-tags as `"<itemId>:<tagId>"`. On the web, the version is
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
