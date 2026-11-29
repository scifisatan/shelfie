// Bindings not declared in wrangler.toml [vars]. Secrets come from `wrangler secret put` in production
// and from backend/.dev.vars (git-ignored) in local dev. Missing keys disable that provider.
interface Env {
  TMDB_KEY?: string;
  RAWG_KEY?: string;
  /** Optional Workers Rate Limiting binding (see wrangler.toml). Absent: no rate limiting. */
  SEARCH_LIMITER?: RateLimit;
  /** Google OAuth "Web application" client. The Android app requests ID tokens for this same client. */
  GOOGLE_WEB_CLIENT_ID?: string;
  GOOGLE_WEB_CLIENT_SECRET?: string;
  /** Signs the OAuth state cookie. */
  AUTH_SECRET?: string;
  /** "dev" enables the fake sign-in route for local testing. Set only in backend/.dev.vars. */
  ENVIRONMENT?: string;
}
