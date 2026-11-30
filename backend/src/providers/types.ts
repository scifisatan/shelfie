import type { CatalogItem, Category } from "../schema";

export class ProviderError extends Error {
  constructor(message: string, readonly status?: number) {
    super(message);
  }
}

/** Sent upstream so providers can identify (and contact) us; AniList and Open Library ask for this. */
export const APP_VERSION = "0.2.0";
export const APP_URL = "https://shelfie.abi-stha-129.workers.dev";
export const userAgent = (appName: string) => `${appName}/${APP_VERSION} (+${APP_URL})`;

/** Upstream failures worth trying another provider for: blocked, rate limited, down or unreachable. */
export function isOutage(e: unknown): boolean {
  if (!(e instanceof ProviderError)) return false;
  const s = e.status;
  return s === undefined || s === 401 || s === 403 || s === 408 || s === 429 || s >= 500;
}

export interface ProviderContext {
  env: Env;
  /** GET/POST JSON with a timeout and the app's User-Agent. Throws ProviderError on non-2xx. */
  fetchJson<T = unknown>(url: string, init?: RequestInit): Promise<T>;
}

export interface Provider {
  id: string;
  name: string;
  categories: Category[];
  /** Shorter queries are not sent upstream (fair use). */
  minQueryLength?: number;
  /** False when a required key is missing. */
  available(env: Env): boolean;
  unavailableReason?: string;
  /** False when the provider has no lookup endpoint (Photon): details come from cached search rows. */
  supportsDetails?: boolean;
  search(ctx: ProviderContext, query: string, category: Category, page: number): Promise<CatalogItem[]>;
  details(ctx: ProviderContext, externalId: string, category: Category): Promise<CatalogItem | undefined>;
}

export function createContext(env: Env, timeoutMs = 8000): ProviderContext {
  return {
    env,
    async fetchJson<T>(url: string, init: RequestInit = {}): Promise<T> {
      const headers = new Headers(init.headers);
      headers.set("User-Agent", userAgent(env.APP_NAME));
      if (!headers.has("Accept")) headers.set("Accept", "application/json");
      let res: Response;
      try {
        res = await fetch(url, { ...init, headers, signal: AbortSignal.timeout(timeoutMs) });
      } catch (e) {
        throw new ProviderError(`upstream unreachable (${new URL(url).host}): ${(e as Error).message}`);
      }
      if (!res.ok) {
        // Drain the body so the connection is released; keep the upstream host in the message for logs.
        await res.body?.cancel().catch(() => {});
        throw new ProviderError(`upstream status ${res.status} from ${new URL(url).host}`, res.status);
      }
      // iTunes answers JSON as text/javascript, so parse the text rather than trusting the content type.
      const text = await res.text();
      try {
        return JSON.parse(text) as T;
      } catch {
        throw new ProviderError(`upstream returned invalid JSON from ${new URL(url).host}`);
      }
    },
  };
}
