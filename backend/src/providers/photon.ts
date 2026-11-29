import type { CatalogItem } from "../schema";
import { compact, nonBlank } from "../text";
import type { Provider } from "./types";

const ORIGIN = "https://photon.komoot.io";

interface PhFeature {
  properties: {
    osm_type?: string; osm_id?: number; osm_value?: string; name?: string; street?: string; housenumber?: string;
    postcode?: string; city?: string; county?: string; state?: string; country?: string;
  };
  geometry?: { coordinates?: number[] };
}

const join = (parts: (string | undefined)[]) => nonBlank([...new Set(parts.filter(Boolean))].join(", "));

function toItem(f: PhFeature): CatalogItem | undefined {
  const p = f.properties;
  const street = nonBlank([p.street, p.housenumber].filter(Boolean).join(" "));
  const name = nonBlank(p.name) ?? street;
  if (!name || !p.osm_type || !p.osm_id) return undefined;
  const kind = p.osm_type === "N" ? "node" : p.osm_type === "W" ? "way" : "relation";
  return {
    source: "photon", externalId: `${p.osm_type}${p.osm_id}`, category: "places", title: name,
    creator: join([p.city ?? p.county, p.country]),
    link: `https://www.openstreetmap.org/${kind}/${p.osm_id}`,
    metadata: compact({
      address: join([street, p.postcode, p.city, p.state, p.country]),
      format: p.osm_value ? p.osm_value.charAt(0).toUpperCase() + p.osm_value.slice(1).replace(/_/g, " ") : undefined,
      longitude: f.geometry?.coordinates?.[0],
      latitude: f.geometry?.coordinates?.[1],
    }),
    seasons: [],
  };
}

/**
 * Places from Photon by komoot (OpenStreetMap, no key). Fair use: min 3 characters, few results, the app
 * name as User-Agent, and results are cached for a day. No lookup endpoint: details come from cached rows.
 */
export const photon: Provider = {
  id: "photon",
  name: "Photon (OpenStreetMap)",
  categories: ["places"],
  minQueryLength: 3,
  supportsDetails: false,
  available: () => true,
  async search(ctx, q, _category, page) {
    if (page > 1) return [];
    const res = await ctx.fetchJson<{ features?: PhFeature[] }>(`${ORIGIN}/api/?q=${encodeURIComponent(q)}&limit=10`);
    const seen = new Set<string>();
    return (res.features ?? []).map(toItem).filter((x): x is CatalogItem => {
      if (!x || seen.has(x.externalId)) return false;
      seen.add(x.externalId);
      return true;
    });
  },
  async details() {
    return undefined;
  },
};
