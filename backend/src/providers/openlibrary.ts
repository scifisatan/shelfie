import type { CatalogItem } from "../schema";
import { compact, joinNames, markdownToText, nonBlank, plainText } from "../text";
import type { Provider, ProviderContext } from "./types";

const ORIGIN = "https://openlibrary.org";
const FIELDS = "key,title,author_name,first_publish_year,cover_i,number_of_pages_median,subject";

interface OlDoc {
  key: string; title: string; author_name?: string[]; first_publish_year?: number; cover_i?: number;
  number_of_pages_median?: number; subject?: string[];
}
interface OlWork {
  key?: string; title?: string; type?: { key?: string }; location?: string;
  description?: string | { value?: string }; covers?: number[]; subjects?: string[]; first_publish_date?: string;
}

export const coverUrl = (id: number) => `https://covers.openlibrary.org/b/id/${id}-L.jpg`;

function toItem(d: OlDoc): CatalogItem {
  const id = d.key.split("/").pop()!;
  return {
    source: "openlibrary", externalId: id, category: "books", title: d.title,
    creator: joinNames(d.author_name ?? []),
    year: d.first_publish_year,
    imageUrl: d.cover_i && d.cover_i > 0 ? coverUrl(d.cover_i) : undefined,
    link: `${ORIGIN}/works/${id}`,
    // Subjects mix genres with list markers ("nyt:...", "award:..."); keep the readable ones.
    metadata: compact({ pageCount: d.number_of_pages_median, genres: (d.subject ?? []).filter((s) => !s.includes(":")).slice(0, 6) }),
    seasons: [],
  };
}

async function searchDocs(ctx: ProviderContext, q: string, limit: number, page = 1): Promise<OlDoc[]> {
  const url = new URL(`${ORIGIN}/search.json`);
  url.searchParams.set("q", q);
  url.searchParams.set("fields", FIELDS);
  url.searchParams.set("limit", String(limit));
  url.searchParams.set("page", String(page));
  const res = await ctx.fetchJson<{ docs?: OlDoc[] }>(url.toString());
  return res.docs ?? [];
}

/** Books from Open Library (no key). External id: work key, e.g. "OL893414W". */
export const openLibrary: Provider = {
  id: "openlibrary",
  name: "Open Library",
  categories: ["books"],
  available: () => true,
  async search(ctx, q, _category, page) {
    return (await searchDocs(ctx, q, 20, page)).map(toItem);
  },
  async details(ctx, externalId) {
    let work = await ctx.fetchJson<OlWork>(`${ORIGIN}/works/${externalId}.json`);
    // Merged works answer with a redirect record pointing at the surviving work.
    if (work.type?.key === "/type/redirect" && work.location) {
      work = await ctx.fetchJson<OlWork>(`${ORIGIN}${work.location}.json`);
    }
    const id = work.key?.split("/").pop() ?? externalId;
    const doc = (await searchDocs(ctx, `key:/works/${id}`, 1))[0];
    const base = doc ? toItem(doc) : undefined;
    const title = work.title ?? base?.title;
    if (!title) return undefined;
    const desc = typeof work.description === "string" ? work.description : work.description?.value;
    const cover = (work.covers ?? []).find((c) => c > 0);
    return {
      ...(base ?? { source: "openlibrary", category: "books", link: `${ORIGIN}/works/${id}`, seasons: [], metadata: {} }),
      externalId: id,
      title,
      imageUrl: base?.imageUrl ?? (cover ? coverUrl(cover) : undefined),
      description: markdownToText(desc),
      metadata: compact({
        ...(base?.metadata ?? {}),
        genres: (work.subjects ?? []).slice(0, 6).length ? (work.subjects ?? []).slice(0, 6) : base?.metadata.genres,
        releaseDate: nonBlank(work.first_publish_date),
      }),
    } as CatalogItem;
  },
};
