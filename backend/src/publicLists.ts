import { z } from "zod";

/**
 * Public lists: a signed-in user publishes one of their synced lists, and anyone with the link can view
 * a read-only page at /l/<slug>. The page is plain server-rendered HTML (no JS, no wasm app), built live
 * from the owner's synced D1 rows and honoring the list's display options.
 */

export const PublishBody = z.object({
  listId: z.string().min(1).max(80),
  showNotes: z.boolean().default(false),
  showRatings: z.boolean().default(true),
  showStatuses: z.boolean().default(true),
});
export type PublishOptions = { showNotes: boolean; showRatings: boolean; showStatuses: boolean };

export interface PublicListInfo { listId: string; slug: string; options: PublishOptions; updatedAt: number }

const BASE62 = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";

/** 10 random base62 characters (~59 bits), rejection-sampled so every character is equally likely. */
export function newSlug(length = 10): string {
  let out = "";
  while (out.length < length) {
    for (const b of crypto.getRandomValues(new Uint8Array(16))) {
      if (b < 248 && out.length < length) out += BASE62[b % 62];
    }
  }
  return out;
}

interface PublicRow { id: string; list_id: string; slug: string; options: string; updated_at: number; revoked: number }
const toInfo = (r: PublicRow): PublicListInfo => ({ listId: r.list_id, slug: r.slug, options: JSON.parse(r.options), updatedAt: r.updated_at });

export class PublishError extends Error {
  constructor(public readonly code: string, public readonly status: 404 | 409) { super(code); }
}

/** Publishes [listId] (or updates its options). Re-publishing after an unpublish issues a new slug. */
export async function publish(db: D1Database, userId: string, body: z.infer<typeof PublishBody>, now = Date.now()): Promise<PublicListInfo> {
  const list = await db.prepare("SELECT deleted FROM shelf_list WHERE user_id = ? AND id = ?").bind(userId, body.listId).first<{ deleted: number }>();
  if (!list) throw new PublishError("not_synced", 409);
  if (list.deleted) throw new PublishError("list_deleted", 404);
  const options = JSON.stringify({ showNotes: body.showNotes, showRatings: body.showRatings, showStatuses: body.showStatuses });
  const row = await db
    .prepare(
      `INSERT INTO public_list (id, user_id, list_id, slug, options, created_at, updated_at, revoked)
       VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?6, 0)
       ON CONFLICT(user_id, list_id) DO UPDATE SET
         options = excluded.options, updated_at = excluded.updated_at,
         slug = CASE WHEN public_list.revoked = 1 THEN excluded.slug ELSE public_list.slug END,
         revoked = 0
       RETURNING id, list_id, slug, options, updated_at, revoked`,
    )
    .bind(crypto.randomUUID(), userId, body.listId, newSlug(), options, now)
    .first<PublicRow>();
  return toInfo(row!);
}

export async function unpublish(db: D1Database, userId: string, listId: string, now = Date.now()): Promise<void> {
  await db.batch([
    db.prepare("UPDATE public_list SET revoked = 1, updated_at = ? WHERE user_id = ? AND list_id = ?").bind(now, userId, listId),
    db.prepare("DELETE FROM public_list_og WHERE user_id = ? AND list_id = ?").bind(userId, listId),
  ]);
}

// ---- preview card (og:image), rendered by the app ----

export const MAX_OG_BYTES = 500 * 1024;

/** JPEG or PNG by magic bytes, whatever the Content-Type says. */
export function imageType(bytes: Uint8Array): "image/jpeg" | "image/png" | null {
  if (bytes.length > 3 && bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff) return "image/jpeg";
  if (bytes.length > 8 && bytes[0] === 0x89 && bytes[1] === 0x50 && bytes[2] === 0x4e && bytes[3] === 0x47) return "image/png";
  return null;
}

/** Stores the card for a published list of [userId]. False if the list isn't published. */
export async function saveOgImage(db: D1Database, userId: string, listId: string, bytes: Uint8Array, type: string, now = Date.now()): Promise<boolean> {
  const pub = await db.prepare("SELECT 1 AS ok FROM public_list WHERE user_id = ? AND list_id = ? AND revoked = 0").bind(userId, listId).first();
  if (!pub) return false;
  await db
    .prepare(
      `INSERT INTO public_list_og (user_id, list_id, content_type, bytes, updated_at) VALUES (?, ?, ?, ?, ?)
       ON CONFLICT(user_id, list_id) DO UPDATE SET content_type = excluded.content_type, bytes = excluded.bytes, updated_at = excluded.updated_at`,
    )
    .bind(userId, listId, type, bytes, now)
    .run();
  return true;
}

export async function ogImage(db: D1Database, list: PageList): Promise<{ type: string; bytes: Uint8Array } | null> {
  const row = await db
    .prepare("SELECT content_type, bytes FROM public_list_og WHERE user_id = ? AND list_id = ?")
    .bind(list.user_id, list.list_id)
    .first<{ content_type: string; bytes: ArrayBuffer | number[] }>();
  if (!row) return null;
  const bytes = row.bytes instanceof ArrayBuffer ? new Uint8Array(row.bytes) : new Uint8Array(row.bytes);
  return { type: row.content_type, bytes };
}

export async function myPublicLists(db: D1Database, userId: string): Promise<PublicListInfo[]> {
  const { results } = await db
    .prepare("SELECT id, list_id, slug, options, updated_at, revoked FROM public_list WHERE user_id = ? AND revoked = 0")
    .bind(userId)
    .all<PublicRow>();
  return results.map(toInfo);
}

// ---- the public page ----

interface PageList {
  user_id: string; list_id: string; options: string; updated_at: number; name: string; category: string;
  owner: string | null; picture: string | null; og_updated_at: number | null; og_type: string | null;
}
interface PageItem {
  title: string; subtitle: string | null; year: number | null; image_url: string | null; category: string;
  status: string; rating: number | null; notes: string | null; pinned: number;
}

/** The published list behind [slug], or null if unknown, unpublished, or the list was deleted. */
export async function publicListBySlug(db: D1Database, slug: string): Promise<PageList | null> {
  if (!/^[0-9A-Za-z]{10}$/.test(slug)) return null;
  return db
    .prepare(
      `SELECT p.user_id, p.list_id, p.options, p.updated_at, l.name, l.category, u.name AS owner, u.picture_url AS picture,
              o.updated_at AS og_updated_at, o.content_type AS og_type
       FROM public_list p
       JOIN shelf_list l ON l.user_id = p.user_id AND l.id = p.list_id AND l.deleted = 0
       JOIN app_user u ON u.id = p.user_id
       LEFT JOIN public_list_og o ON o.user_id = p.user_id AND o.list_id = p.list_id
       WHERE p.slug = ? AND p.revoked = 0`,
    )
    .bind(slug)
    .first<PageList>();
}

export async function publicListItems(db: D1Database, list: PageList): Promise<PageItem[]> {
  const { results } = await db
    .prepare(
      `SELECT title, subtitle, year, image_url, category, status, rating, notes, pinned FROM item
       WHERE user_id = ? AND list_id = ? AND deleted = 0
       ORDER BY pinned DESC, position, created_at LIMIT 1000`,
    )
    .bind(list.user_id, list.list_id)
    .all<PageItem>();
  return results;
}

const LABELS: Record<string, [string, string | null, string]> = {
  movies: ["Not started", "Watching", "Watched"], tv: ["Not started", "Watching", "Watched"],
  books: ["Not started", "Reading", "Read"], games: ["Not started", "Playing", "Played"],
  board_games: ["Not started", "Playing", "Played"], anime: ["Not started", "Watching", "Watched"],
  manga: ["Not started", "Reading", "Read"], podcasts: ["Not started", "Listening", "Listened"],
  albums: ["Not started", "Listening", "Listened"], wines: ["Not tried", null, "Tasted"], beers: ["Not tried", null, "Tasted"],
  links: ["Unread", null, "Read"], places: ["Want to go", null, "Visited"],
};

function statusLabel(category: string, status: string): string {
  const [planned, inProgress, completed] = LABELS[category] ?? ["Not started", "In progress", "Completed"];
  if (status === "planned") return planned;
  if (status === "in_progress") return inProgress ?? "In progress";
  if (status === "completed") return completed;
  return "Dropped";
}

export function escapeHtml(s: string): string {
  return s.replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]!);
}

/** Only http(s) image URLs make it into src/og:image. */
function safeUrl(url: string | null): string | null {
  if (!url) return null;
  try {
    const u = new URL(url);
    return u.protocol === "https:" || u.protocol === "http:" ? u.href : null;
  } catch {
    return null;
  }
}

function stars(rating: number): string {
  const r = Math.round(rating * 2) / 2;
  return `★ ${Number.isInteger(r) ? r.toFixed(1) : r}`;
}

const STYLE = `
:root{color-scheme:light dark;--bg:#fdf8f6;--surface:#fff;--container:#f6ece8;--primary:#8f4c38;--on-primary-c:#3a0b01;--primary-c:#ffdbd1;
--text:#231917;--muted:#6f5c57;--outline:#e3d3ce;--chip:#efe0db}
@media (prefers-color-scheme:dark){:root{--bg:#1a1110;--surface:#231917;--container:#2c201d;--primary:#ffb5a0;--on-primary-c:#ffdbd1;--primary-c:#723523;
--text:#f1dfda;--muted:#d8c2bc;--outline:#53433f;--chip:#3b2d29}}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--text);font:16px/1.45 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif}
main{max-width:880px;margin:0 auto;padding:24px 16px 48px}
.hero{background:var(--primary-c);color:var(--on-primary-c);border-radius:32px;padding:24px;margin-bottom:24px}
.covers{display:grid;grid-template-columns:repeat(6,1fr);gap:6px;margin-bottom:16px}
.covers img{width:100%;aspect-ratio:2/3;object-fit:cover;border-radius:10px;background:var(--chip)}
h1{font-size:clamp(28px,6vw,44px);line-height:1.1;margin:0 0 8px;font-weight:700;letter-spacing:-.01em}
.meta{display:flex;align-items:center;gap:10px;font-size:15px;opacity:.9}.meta img{width:28px;height:28px;border-radius:50%}
ul{list-style:none;margin:0;padding:0;display:grid;gap:10px}
li{display:flex;gap:14px;background:var(--surface);border:1px solid var(--outline);border-radius:20px;padding:12px}
li img,.ph{width:56px;height:84px;flex:none;object-fit:cover;border-radius:12px;background:var(--chip)}
.t{font-weight:600;font-size:17px}.s{color:var(--muted);font-size:14px}
.row{display:flex;flex-wrap:wrap;gap:8px;margin-top:6px;align-items:center}
.chip{background:var(--chip);border-radius:999px;padding:2px 10px;font-size:13px}.chip.done{background:var(--primary);color:var(--bg)}
.rating{color:var(--primary);font-weight:600;font-size:14px}.notes{margin-top:6px;font-size:14px;white-space:pre-wrap}
footer{margin-top:32px;text-align:center;color:var(--muted);font-size:14px}a{color:var(--primary)}
@media (max-width:520px){.covers{grid-template-columns:repeat(4,1fr)}.covers img:nth-child(n+5){display:none}}
`;

export function renderPublicList(list: PageList, items: PageItem[], origin: string, appName: string, pageUrl: string): string {
  const opts: PublishOptions = { showNotes: false, showRatings: true, showStatuses: true, ...JSON.parse(list.options) };
  const owner = list.owner?.trim().split(/\s+/)[0] ?? null; // first name only
  const count = items.length === 1 ? "1 item" : `${items.length} items`;
  const covers = items.map((i) => safeUrl(i.image_url)).filter((u): u is string => !!u);
  const title = escapeHtml(list.name);
  const description = escapeHtml(`${count}${owner ? ` · by ${owner}` : ""} on ${appName}`);
  // The app-rendered card when there is one (versioned URL so chat apps refetch it), else the first cover.
  const card = list.og_updated_at != null ? `${pageUrl}/og.${list.og_type === "image/png" ? "png" : "jpg"}?v=${list.og_updated_at}` : null;
  const ogImage = card ?? covers[0];
  const avatar = safeUrl(list.picture);

  const rows = items
    .map((i) => {
      const img = safeUrl(i.image_url);
      const sub = [i.subtitle, i.year?.toString()].filter(Boolean).join(" · ");
      const chip = opts.showStatuses
        ? `<span class="chip${i.status === "completed" ? " done" : ""}">${escapeHtml(statusLabel(i.category, i.status))}</span>`
        : "";
      const rating = opts.showRatings && i.rating != null ? `<span class="rating">${stars(i.rating)}</span>` : "";
      const notes = opts.showNotes && i.notes ? `<div class="notes">${escapeHtml(i.notes)}</div>` : "";
      return `<li>${img ? `<img src="${escapeHtml(img)}" alt="" loading="lazy" referrerpolicy="no-referrer">` : `<div class="ph"></div>`}
<div><div class="t">${escapeHtml(i.title)}</div>${sub ? `<div class="s">${escapeHtml(sub)}</div>` : ""}
${chip || rating ? `<div class="row">${chip}${rating}</div>` : ""}${notes}</div></li>`;
    })
    .join("\n");

  return `<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="robots" content="noindex">
<title>${title} · ${escapeHtml(appName)}</title>
<meta name="description" content="${description}">
<meta property="og:type" content="website"><meta property="og:site_name" content="${escapeHtml(appName)}">
<meta property="og:title" content="${title}"><meta property="og:description" content="${description}">
<meta property="og:url" content="${escapeHtml(pageUrl)}">
${ogImage ? `<meta property="og:image" content="${escapeHtml(ogImage)}"><meta name="twitter:image" content="${escapeHtml(ogImage)}">` : ""}
${card ? `<meta property="og:image:width" content="1200"><meta property="og:image:height" content="630"><meta property="og:image:type" content="${list.og_type === "image/png" ? "image/png" : "image/jpeg"}"><meta property="og:image:alt" content="${title}">` : ""}
<meta name="twitter:card" content="${ogImage ? "summary_large_image" : "summary"}">
<meta name="twitter:title" content="${title}"><meta name="twitter:description" content="${description}">
<style>${STYLE}</style></head><body><main>
<section class="hero">
${covers.length ? `<div class="covers">${covers.slice(0, 6).map((u) => `<img src="${escapeHtml(u)}" alt="" referrerpolicy="no-referrer">`).join("")}</div>` : ""}
<h1>${title}</h1>
<div class="meta">${avatar && owner ? `<img src="${escapeHtml(avatar)}" alt="" referrerpolicy="no-referrer">` : ""}<span>${owner ? `${escapeHtml(owner)} · ` : ""}${count}</span></div>
</section>
${items.length ? `<ul>${rows}</ul>` : `<p class="s">This list is empty.</p>`}
<footer>Made with <a href="${escapeHtml(origin)}/">${escapeHtml(appName)}</a></footer>
</main></body></html>`;
}

export function renderNotFound(origin: string, appName: string): string {
  return `<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="robots" content="noindex"><title>List not found · ${escapeHtml(appName)}</title><style>${STYLE}</style></head>
<body><main><section class="hero"><h1>This list isn't available</h1><p>The link may be wrong, or the owner made the list private.</p></section>
<footer>Made with <a href="${escapeHtml(origin)}/">${escapeHtml(appName)}</a></footer></main></body></html>`;
}
