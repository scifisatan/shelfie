// Bindings not declared in wrangler.toml [vars]. Secrets come from `wrangler secret put` in production
// and from backend/.dev.vars (git-ignored) in local dev. Missing keys disable that provider.
interface Env {
  TMDB_KEY?: string;
  RAWG_KEY?: string;
  /** Optional Workers Rate Limiting binding (see wrangler.toml). Absent: no rate limiting. */
  SEARCH_LIMITER?: RateLimit;
}
