const ENTITIES: Record<string, string> = {
  "&amp;": "&", "&quot;": '"', "&#39;": "'", "&apos;": "'", "&lt;": "<", "&gt;": ">", "&nbsp;": " ",
  "&#8217;": "’", "&mdash;": "—", "&ndash;": "–", "&hellip;": "…",
};

/** Provider descriptions often carry light HTML (TVmaze, AniList, RAWG, TMDB). Return plain text. */
export function plainText(input: string | null | undefined): string | undefined {
  if (!input || !input.trim()) return undefined;
  let s = input.replace(/\r\n/g, "\n").replace(/<br\s*\/?>|<\/p>\s*<p[^>]*>/gi, "\n").replace(/<[^>]+>/g, "");
  for (const [k, v] of Object.entries(ENTITIES)) s = s.split(k).join(v);
  s = s.split("\n").map((l) => l.trim()).join("\n").replace(/\n{3,}/g, "\n\n").trim();
  return s || undefined;
}

/**
 * Open Library descriptions are Markdown: "**bold**", "*italic*", "[text](url)", reference links
 * ("([source][1])" plus "[1]: https://...") and "----" rules. Return plain text.
 */
export function markdownToText(input: string | null | undefined): string | undefined {
  if (!input || !input.trim()) return undefined;
  let s = input.replace(/\r\n/g, "\n");
  s = s.replace(/^\s*\[[^\]]+\]:\s*\S+.*$/gm, ""); // reference definitions
  s = s.replace(/\(\s*\[(?:source|Source)\]\[\d+\]\s*\)/g, ""); // "([source][1])"
  s = s.replace(/!\[([^\]]*)\]\([^)]*\)/g, "$1"); // images
  s = s.replace(/\[([^\]]+)\]\([^)]*\)/g, "$1").replace(/\[([^\]]+)\]\[\d+\]/g, "$1"); // links
  s = s.replace(/^\s*(?:-{3,}|\*{3,}|_{3,})\s*$/gm, ""); // rules
  s = s.replace(/^\s{0,3}#{1,6}\s+/gm, "").replace(/^\s{0,3}>\s?/gm, ""); // headings, quotes
  s = s.replace(/(\*\*|__)(?=\S)([\s\S]*?\S)\1/g, "$2").replace(/(^|[^\w*])(\*|_)(?=\S)([^*_\n]*?\S)\2(?![\w*])/g, "$1$3"); // emphasis
  s = s.replace(/\\([*_\[\]()#>-])/g, "$1"); // escapes
  return plainText(s);
}

/** "2022-02-18" or "2022-02-18T12:00:00Z" -> 2022. */
export function yearOf(date: string | null | undefined): number | undefined {
  if (!date || date.length < 4) return undefined;
  const y = Number.parseInt(date.slice(0, 4), 10);
  return y >= 1 && y <= 9999 ? y : undefined;
}

export function nonBlank(s: string | null | undefined): string | undefined {
  const t = s?.trim();
  return t ? t : undefined;
}

export const round1 = (n: number) => Math.round(n * 10) / 10;

export function joinNames(names: (string | null | undefined)[], max = 2): string | undefined {
  return nonBlank(names.filter((n): n is string => !!n?.trim()).slice(0, max).join(", "));
}

/** Drops undefined, empty arrays and empty records so cached JSON stays small. */
export function compact<T extends Record<string, unknown>>(obj: T): T {
  const out: Record<string, unknown> = {};
  for (const [k, v] of Object.entries(obj)) {
    if (v === undefined || v === null) continue;
    if (Array.isArray(v) && v.length === 0) continue;
    if (typeof v === "object" && !Array.isArray(v) && Object.keys(v as object).length === 0) continue;
    out[k] = v;
  }
  return out as T;
}
