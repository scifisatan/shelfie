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

const MARKETING_URL = "https://shelfie-landing.abi-stha-129.workers.dev";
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

/** What "Add to my shelf" copies: the list's name and type plus each item's catalog fields. The visitor's copy
 * starts fresh, so statuses, ratings and notes are never included. */
export async function sharedListJson(db: D1Database, list: PageList) {
  const { results } = await db
    .prepare(
      `SELECT title, subtitle, year, image_url, link, external_id, source, category FROM item
       WHERE user_id = ? AND list_id = ? AND deleted = 0
       ORDER BY pinned DESC, position, created_at LIMIT 1000`,
    )
    .bind(list.user_id, list.list_id)
    .all<{ title: string; subtitle: string | null; year: number | null; image_url: string | null; link: string | null; external_id: string | null; source: string | null; category: string }>();
  return {
    name: list.name,
    category: list.category,
    owner: list.owner?.trim().split(/\s+/)[0] ?? null,
    items: results.map((i) => ({
      title: i.title, category: i.category, subtitle: i.subtitle, year: i.year, imageUrl: safeUrl(i.image_url),
      link: i.link, externalId: i.external_id, source: i.source,
    })),
  };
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

// Brand look, matching the app's ui/theme (Color.kt light and dark schemes, Type.kt, rounded shapes).
// The fonts are the app's own TTFs, served by the Worker's assets at /fonts/ (see app/webApp/build.gradle.kts).
const FONTS = [
  ["Unbounded", 800, "unbounded_extrabold"],
  ["Figtree", 400, "figtree_regular"],
  ["Figtree", 600, "figtree_semibold"],
  ["Figtree", 800, "figtree_extrabold"],
] as const;

const STYLE = `
${FONTS.map(([family, weight, file]) => `@font-face{font-family:"${family}";font-weight:${weight};font-style:normal;font-display:swap;src:url(/fonts/${file}.ttf) format("truetype")}`).join("\n")}
:root{color-scheme:light dark;
--bg:#fdf7ff;--on-surface:#1c1b20;--on-surface-v:#484551;--outline:#797582;--outline-v:#cac4d2;
--sc-lowest:#fff;--sc-low:#f7f2fa;--sc:#f2ecf4;--sc-high:#ece6ee;--sc-highest:#e6e1e9;
--primary:#6649bd;--on-primary:#fff;--primary-c:#e8deff;--on-primary-c:#4e2ea4;
--secondary:#006c50;--secondary-c:#9cf4d0;--on-secondary-c:#00513c;
--tertiary:#964169;--tertiary-c:#ffd8e5;--on-tertiary-c:#792951;
--hero:#c9b8ff;--on-hero:#1f1048;--hero-dot1:#ffb3d1;--hero-dot2:#9eebcb;--hero-dot3:#ffe38a;--hero-dot4:#a8d8ff}
@media (prefers-color-scheme:dark){:root{
--bg:#141318;--on-surface:#e6e1e9;--on-surface-v:#cac4d2;--outline:#938e9c;--outline-v:#484551;
--sc-lowest:#0f0d13;--sc-low:#1c1b20;--sc:#201f24;--sc-high:#2b292f;--sc-highest:#36343a;
--primary:#cdbdff;--on-primary:#370c8d;--primary-c:#4e2ea4;--on-primary-c:#e8deff;
--secondary:#80d7b5;--secondary-c:#00513c;--on-secondary-c:#9cf4d0;
--tertiary:#ffb0cf;--tertiary-c:#792951;--on-tertiary-c:#ffd8e5;
--hero:#4e2ea4;--on-hero:#e8deff}}
*{box-sizing:border-box}
body{margin:0;background:var(--bg);color:var(--on-surface);font:16px/1.45 "Figtree",system-ui,-apple-system,"Segoe UI",Roboto,sans-serif}
main{max-width:880px;margin:0 auto;padding:24px 16px 48px}
.hero{position:relative;overflow:hidden;background:var(--hero);color:var(--on-hero);border-radius:28px;padding:24px;margin-bottom:24px}
.hero::before,.hero::after{content:"";position:absolute;border-radius:50%;pointer-events:none;opacity:.55}
.hero::before{width:180px;height:180px;right:-50px;top:-60px;background:var(--hero-dot1)}
.hero::after{width:120px;height:120px;right:70px;bottom:-70px;background:var(--hero-dot2)}
.hero>*{position:relative}
.brand{display:inline-block;font:800 12px/1 "Unbounded",system-ui,sans-serif;letter-spacing:.04em;text-transform:uppercase;background:var(--on-hero);color:var(--hero);border-radius:999px;padding:6px 10px;margin-bottom:14px}
.covers{display:grid;grid-template-columns:repeat(6,1fr);gap:8px;margin-bottom:18px}
.covers img{width:100%;aspect-ratio:2/3;object-fit:cover;border-radius:12px;background:var(--sc-high)}
h1{font-family:"Unbounded",system-ui,sans-serif;font-weight:800;font-size:clamp(28px,6vw,44px);line-height:1.1;margin:0 0 10px;letter-spacing:-.01em;overflow-wrap:anywhere}
.meta{display:flex;align-items:center;gap:10px;font-size:15px;font-weight:600}.meta img{width:28px;height:28px;border-radius:50%}
ul{list-style:none;margin:0;padding:0;display:grid;gap:10px}
li{display:flex;gap:14px;background:var(--sc-low);border:1px solid var(--outline-v);border-radius:20px;padding:12px}
li img,.ph{width:56px;height:84px;flex:none;object-fit:cover;border-radius:12px;background:var(--sc-highest)}
.t{font-weight:600;font-size:17px;line-height:1.3}.s{color:var(--on-surface-v);font-size:14px}
.row{display:flex;flex-wrap:wrap;gap:8px;margin-top:8px;align-items:center}
.chip{background:var(--sc-highest);color:var(--on-surface-v);border-radius:999px;padding:3px 12px;font-size:13px;font-weight:600}
.chip.prog{background:var(--tertiary-c);color:var(--on-tertiary-c)}.chip.done{background:var(--secondary-c);color:var(--on-secondary-c)}
.rating{color:var(--tertiary);font-weight:800;font-size:14px}.notes{margin-top:6px;font-size:14px;white-space:pre-wrap}
.empty{background:var(--sc-low);border-radius:20px;padding:20px;color:var(--on-surface-v)}
footer{margin-top:32px;text-align:center;color:var(--on-surface-v);font-size:14px}
footer a{display:inline-block;margin-left:4px;background:var(--primary);color:var(--on-primary);border-radius:999px;padding:6px 14px;font-weight:600;text-decoration:none}
a{color:var(--primary)}
.cta{display:inline-flex;align-items:center;gap:8px;margin-top:18px;background:var(--on-hero);color:var(--hero);border-radius:999px;padding:12px 22px;font:800 15px/1 "Figtree",system-ui,sans-serif;text-decoration:none}
.cta:hover{filter:brightness(1.1)}.cta-note{margin:8px 0 0;font-size:13px;opacity:.8}
@media (max-width:520px){.covers{grid-template-columns:repeat(4,1fr)}.covers img:nth-child(n+5){display:none}}
`;

/** Shared head bits: brand fonts preload, theme color and favicons, same as the web app's index.html. */
const BRAND_HEAD = `<meta name="theme-color" content="#6649BD">
<link rel="icon" href="/favicon.svg" type="image/svg+xml"><link rel="icon" href="/favicon-32.png" sizes="32x32" type="image/png">
<link rel="apple-touch-icon" href="/apple-touch-icon.png">
<link rel="preload" href="/fonts/unbounded_extrabold.ttf" as="font" type="font/ttf" crossorigin>
<style>${STYLE}</style>`;

export function renderPublicList(list: PageList, items: PageItem[], origin: string, appName: string, pageUrl: string, slug: string): string {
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
        ? `<span class="chip${i.status === "completed" ? " done" : i.status === "in_progress" ? " prog" : ""}">${escapeHtml(statusLabel(i.category, i.status))}</span>`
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
${BRAND_HEAD}</head><body><main>
<section class="hero">
<span class="brand">${escapeHtml(appName)}</span>
${covers.length ? `<div class="covers">${covers.slice(0, 6).map((u) => `<img src="${escapeHtml(u)}" alt="" referrerpolicy="no-referrer">`).join("")}</div>` : ""}
<h1>${title}</h1>
<div class="meta">${avatar && owner ? `<img src="${escapeHtml(avatar)}" alt="" referrerpolicy="no-referrer">` : ""}<span>${owner ? `${escapeHtml(owner)} · ` : ""}${count}</span></div>
${items.length ? `<a class="cta" href="${escapeHtml(origin)}/add/${escapeHtml(slug)}">＋ Add to my shelf</a>
<p class="cta-note">Copies all ${count} into your own ${escapeHtml(appName)}. No account needed.</p>` : ""}
</section>
${items.length ? `<ul>${rows}</ul>` : `<p class="empty">This list is empty.</p>`}
<footer>Made with <a href="${escapeHtml(MARKETING_URL)}">${escapeHtml(appName)}</a></footer>
</main></body></html>`;
}

export function renderNotFound(origin: string, appName: string): string {
  return `<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="robots" content="noindex"><title>List not found · ${escapeHtml(appName)}</title>${BRAND_HEAD}</head>
<body><main><section class="hero"><span class="brand">${escapeHtml(appName)}</span><h1>This list isn't available</h1><p>The link may be wrong, or the owner made the list private.</p></section>
<footer>Made with <a href="${escapeHtml(MARKETING_URL)}">${escapeHtml(appName)}</a></footer></main></body></html>`;
}
