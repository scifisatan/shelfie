import { z } from "zod";
import { CATEGORIES, ITEM_STATUSES } from "./schema";

/**
 * Sync of the user's own data: folders, lists, items, tags and item-tags (provider caches and TV seasons
 * are not synced). Rows carry a hybrid logical clock (`hlc`) from the device that last edited them; on
 * conflict the larger hlc wins (last write wins, per row). Deletes are tombstones (`deleted = true`).
 *
 * Writes are kept low for the Workers Free plan: a push is one counter update plus one statement per
 * table (`INSERT ... SELECT FROM json_each(?)`), and a pull is one batch of five selects.
 */

type ColType = "text" | "int" | "real" | "bool";
interface Col { name: string; type: ColType; nullable?: boolean; max?: number; enum?: readonly string[] }

const common = (cols: Col[]): Col[] => [
  { name: "id", type: "text", max: 80 },
  ...cols,
  { name: "created_at", type: "int" },
  { name: "updated_at", type: "int" },
  { name: "deleted", type: "bool" },
  { name: "hlc", type: "text", max: 40 },
];

export const SYNC_TABLES = {
  folder: common([
    { name: "name", type: "text", max: 500 },
    { name: "position", type: "int" },
  ]),
  shelf_list: common([
    { name: "folder_id", type: "text", nullable: true, max: 80 },
    { name: "name", type: "text", max: 500 },
    { name: "category", type: "text", max: 40 },
    { name: "sort", type: "text", max: 40 },
    { name: "position", type: "int" },
  ]),
  item: common([
    { name: "list_id", type: "text", max: 80 },
    { name: "category", type: "text", enum: CATEGORIES },
    { name: "title", type: "text", max: 1000 },
    { name: "subtitle", type: "text", nullable: true, max: 1000 },
    { name: "year", type: "int", nullable: true },
    { name: "image_url", type: "text", nullable: true, max: 2048 },
    { name: "link", type: "text", nullable: true, max: 2048 },
    { name: "external_id", type: "text", nullable: true, max: 200 },
    { name: "source", type: "text", nullable: true, max: 40 },
    { name: "status", type: "text", enum: ITEM_STATUSES },
    { name: "rating", type: "real", nullable: true },
    { name: "notes", type: "text", nullable: true, max: 20000 },
    { name: "pinned", type: "bool" },
    { name: "position", type: "int" },
    { name: "started_at", type: "int", nullable: true },
    { name: "completed_at", type: "int", nullable: true },
    { name: "last_interaction_at", type: "int" },
    { name: "description", type: "text", nullable: true, max: 20000 },
    { name: "metadata", type: "text", nullable: true, max: 20000 },
    { name: "details_fetched_at", type: "int", nullable: true },
  ]),
  tag: common([
    { name: "name", type: "text", max: 200 },
    { name: "color", type: "int", nullable: true },
  ]),
  item_tag: common([
    { name: "item_id", type: "text", max: 80 },
    { name: "tag_id", type: "text", max: 80 },
  ]),
} as const satisfies Record<string, Col[]>;

export type SyncTable = keyof typeof SYNC_TABLES;
export const TABLE_NAMES = Object.keys(SYNC_TABLES) as SyncTable[];

/** "<millis:15>-<counter:5>-<node:8 hex>", which sorts as text in clock order. */
export const HLC_PATTERN = /^\d{15}-\d{5}-[0-9a-f]{8}$/;

export const MAX_PUSH_ROWS = 500;
export const MAX_PULL_ROWS = 500;
export const MAX_BODY_BYTES = 1_000_000;

function colSchema(c: Col): z.ZodType {
  let s: z.ZodType;
  switch (c.type) {
    case "text":
      s = c.enum ? z.enum(c.enum as [string, ...string[]]) : z.string().max(c.max ?? 1000);
      if (c.name === "hlc") s = z.string().regex(HLC_PATTERN);
      if (c.name === "id") s = z.string().min(1).max(80);
      break;
    case "int": s = z.number().int().safe(); break;
    case "real": s = z.number().finite(); break;
    case "bool": s = z.union([z.boolean(), z.literal(0), z.literal(1)]).transform((v) => v === true || v === 1); break;
  }
  return c.nullable ? s.nullable().optional().transform((v) => v ?? null) : s;
}

const rowSchemas = Object.fromEntries(
  TABLE_NAMES.map((t) => [t, z.object(Object.fromEntries(SYNC_TABLES[t].map((c) => [c.name, colSchema(c)])))]),
) as unknown as Record<SyncTable, z.ZodType<Record<string, unknown>>>;

export const SyncRequest = z.object({
  cursor: z.number().int().min(0).default(0),
  limit: z.number().int().min(1).max(MAX_PULL_ROWS).default(MAX_PULL_ROWS),
  changes: z
    .object(Object.fromEntries(TABLE_NAMES.map((t) => [t, z.array(rowSchemas[t]).optional()])) as unknown as Record<SyncTable, z.ZodOptional<z.ZodArray<z.ZodType<Record<string, unknown>>>>>)
    .default({}),
});
export type SyncRequest = z.infer<typeof SyncRequest>;

export type Changes = Partial<Record<SyncTable, Record<string, unknown>[]>>;
export interface SyncResponse { changes: Changes; cursor: number; hasMore: boolean; accepted: number }

export function countRows(changes: Changes): number {
  return TABLE_NAMES.reduce((n, t) => n + (changes[t]?.length ?? 0), 0);
}

function upsertSql(table: SyncTable): string {
  const cols = SYNC_TABLES[table].map((c) => c.name);
  const extract = cols.map((c) => `json_extract(value, '$.${c}')`).join(", ");
  const updates = cols.filter((c) => c !== "id").map((c) => `${c} = excluded.${c}`).join(", ");
  // `WHERE true` keeps SQLite from reading ON CONFLICT as part of the SELECT.
  return `INSERT INTO ${table} (user_id, ${cols.join(", ")}, server_version)
    SELECT ?1, ${extract}, ?2 + CAST(key AS INTEGER) + 1 FROM json_each(?3) WHERE true
    ON CONFLICT(user_id, id) DO UPDATE SET ${updates}, server_version = excluded.server_version
    WHERE excluded.hlc > ${table}.hlc`;
}

/** Applies pushed rows for [userId]. Returns how many rows were sent (older ones are skipped by the WHERE). */
export async function push(db: D1Database, userId: string, changes: Changes): Promise<number> {
  const total = countRows(changes);
  if (total === 0) return 0;
  // Reserve one server_version per row: [end - total + 1, end].
  const reserved = await db
    .prepare(
      `INSERT INTO sync_state (user_id, version) VALUES (?1, ?2)
       ON CONFLICT(user_id) DO UPDATE SET version = version + excluded.version RETURNING version`,
    )
    .bind(userId, total)
    .first<{ version: number }>();
  let base = reserved!.version - total;
  const statements: D1PreparedStatement[] = [];
  for (const t of TABLE_NAMES) {
    const rows = changes[t];
    if (!rows?.length) continue;
    statements.push(db.prepare(upsertSql(t)).bind(userId, base, JSON.stringify(rows)));
    base += rows.length;
  }
  await db.batch(statements);
  return total;
}

const BOOL_COLS = new Set(TABLE_NAMES.flatMap((t) => SYNC_TABLES[t].filter((c) => c.type === "bool").map((c) => c.name)));

/** Rows changed after [cursor], oldest first, at most [limit]. */
export async function pull(db: D1Database, userId: string, cursor: number, limit: number): Promise<Omit<SyncResponse, "accepted">> {
  const results = await db.batch(
    TABLE_NAMES.map((t) =>
      db
        .prepare(`SELECT ${SYNC_TABLES[t].map((c) => c.name).join(", ")}, server_version FROM ${t}
                  WHERE user_id = ? AND server_version > ? ORDER BY server_version LIMIT ?`)
        .bind(userId, cursor, limit + 1),
    ),
  );
  // server_version is unique per user across tables, so merging the five pages by version and keeping
  // the first [limit] gives a correct page.
  const merged = TABLE_NAMES.flatMap((t, i) =>
    ((results[i]?.results ?? []) as Record<string, unknown>[]).map((row) => ({ t, row, v: row.server_version as number })),
  ).sort((a, b) => a.v - b.v);
  const page = merged.slice(0, limit);
  const changes: Changes = {};
  for (const { t, row } of page) {
    const out: Record<string, unknown> = {};
    for (const [k, v] of Object.entries(row)) {
      if (k === "server_version") continue;
      out[k] = BOOL_COLS.has(k) ? v === 1 || v === true : v;
    }
    (changes[t] ??= []).push(out);
  }
  return { changes, cursor: page.length ? page[page.length - 1]!.v : cursor, hasMore: merged.length > limit };
}

/** Removes everything stored for [userId]: synced rows, public links, sessions, the sync counter and the user. */
export async function deleteAccount(db: D1Database, userId: string): Promise<void> {
  await db.batch([
    ...TABLE_NAMES.map((t) => db.prepare(`DELETE FROM ${t} WHERE user_id = ?`).bind(userId)),
    db.prepare("DELETE FROM public_list WHERE user_id = ?").bind(userId),
    db.prepare("DELETE FROM public_list_og WHERE user_id = ?").bind(userId),
    db.prepare("DELETE FROM sync_state WHERE user_id = ?").bind(userId),
    db.prepare("DELETE FROM auth_session WHERE user_id = ?").bind(userId),
    db.prepare("DELETE FROM app_user WHERE id = ?").bind(userId),
  ]);
}
