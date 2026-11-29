import { cloudflareTest, readD1Migrations } from "@cloudflare/vitest-plugin";
import { defineConfig } from "vitest/config";

// Tests apply the real D1 migrations to an isolated local database (see test/setup.ts) and never use the
// provider keys from .dev.vars: these test values override them, and every test mocks outbound fetch.
const migrations = await readD1Migrations("./migrations");

export default defineConfig({
  plugins: [
    cloudflareTest({
      wrangler: { configPath: "./wrangler.toml" },
      miniflare: {
        bindings: { TEST_MIGRATIONS: migrations, TMDB_KEY: "test-tmdb-key", RAWG_KEY: "test-rawg-key" },
      },
    }),
  ],
  test: { setupFiles: ["./test/setup.ts"] },
});
