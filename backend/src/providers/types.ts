import type { CatalogItem, Category } from "../schema";

export class ProviderError extends Error {
  constructor(message: string, readonly status?: number) {
    super(message);
  }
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
      headers.set("User-Agent", env.APP_NAME);
      if (!headers.has("Accept")) headers.set("Accept", "application/json");
      let res: Response;
      try {
        res = await fetch(url, { ...init, headers, signal: AbortSignal.timeout(timeoutMs) });
      } catch (e) {
        throw new ProviderError(`upstream unreachable: ${(e as Error).message}`);
      }
      if (!res.ok) throw new ProviderError(`upstream status ${res.status}`, res.status);
      // iTunes answers JSON as text/javascript, so parse the text rather than trusting the content type.
      const text = await res.text();
      try {
        return JSON.parse(text) as T;
      } catch {
        throw new ProviderError("upstream returned invalid JSON");
      }
    },
  };
}
