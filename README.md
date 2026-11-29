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

## Tests

```bash
cd app
./gradlew :shared:testAndroidHostTest       # repository tests (commonTest) on the JVM, in-memory SQLite
./gradlew :shared:iosSimulatorArm64Test     # the same tests on the iOS simulator (needs Xcode)
```

## Backend (Cloudflare Worker, local only)

```bash
cd backend
npm install
npm run db:migrate:local      # apply migrations to the local D1 (Miniflare) database
npm run dev                   # wrangler dev --local  ->  http://localhost:8787
npx tsc --noEmit              # typecheck
npm test                      # Vitest inside the Workers runtime (@cloudflare/vitest-plugin)
```

Routes:

- `GET /health` returns `{ status, app, time }`
- `GET /v1/tokens/:provider` is a stub that returns 501 for now. Metadata search runs on the device:
  provider adapters in shared code declare their auth type (`NONE`, `APP_KEY` or `BROKERED_TOKEN`), and
  the Worker will only mint short-lived tokens for `BROKERED_TOKEN` providers (plus a web-only CORS
  pass-through later). Images are always the provider's URLs and are never stored.
- Everything else is served from the built web app (Workers static assets, SPA fallback). Build it
  first with `./gradlew :webApp:wasmJsBrowserDistribution` so `wrangler dev` serves the UI too.

Only Workers Free plan features are used: Workers, static assets and D1. There is no R2, KV or Queues.
`wrangler.toml` has a placeholder D1 `database_id`, and nothing is deployed yet.
Run `npm run cf-typegen` after editing `wrangler.toml` to regenerate `worker-configuration.d.ts`.

## Data model (sync-ready)

The tables are `folder`, `shelf_list`, `item`, `tag`, `item_tag` and `log_entry` (logbook: one row per
status or rating change). Every write bumps `updated_at` and sets `dirty = 1`, and deletes are tombstones.
Every row has these columns:

| column       | purpose                                         |
|--------------|-------------------------------------------------|
| `id`         | UUIDv7 text primary key, generated on device    |
| `created_at` | epoch millis                                    |
| `updated_at` | epoch millis, used for last-write-wins          |
| `deleted`    | tombstone (soft delete)                         |
| `dirty`      | client only: changed since last sync            |

The D1 migration (`backend/migrations/0001_init.sql`) mirrors these tables with an added `user_id`
and a `server_version` pull cursor.
