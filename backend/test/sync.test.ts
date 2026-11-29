import { createExecutionContext, env, waitOnExecutionContext } from "cloudflare:test";
import { beforeEach, describe, expect, it } from "vitest";
import { createSession, upsertUser } from "../src/auth";
import app from "../src/index";
import { TABLE_NAMES } from "../src/sync";

type Row = Record<string, unknown>;
interface SyncBody { changes: Record<string, Row[]>; cursor: number; hasMore: boolean; accepted: number }

const hlc = (ms: number, counter = 0, node = "aaaaaaaa") =>
  `${String(ms).padStart(15, "0")}-${String(counter).padStart(5, "0")}-${node}`;

const list = (id: string, name: string, clock: string, extra: Row = {}): Row => ({
  id, folder_id: null, name, category: "movies", sort: "manual", position: 0,
  created_at: 1, updated_at: 1, deleted: false, hlc: clock, ...extra,
});
const item = (id: string, title: string, clock: string, extra: Row = {}): Row => ({
  id, list_id: "l1", category: "movies", title, status: "planned", pinned: false, position: 0,
  last_interaction_at: 1, created_at: 1, updated_at: 1, deleted: false, hlc: clock, ...extra,
});

async function signIn(email: string) {
  const user = await upsertUser(env.DB, `dev:${email}`, { email });
  return createSession(env.DB, user.id);
}

async function sync(token: string, body: unknown, method = "POST", path = "/v1/sync") {
  const ctx = createExecutionContext();
  const res = await app.fetch(
    new Request(`http://localhost${path}`, {
      method, headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
      body: body === undefined ? undefined : JSON.stringify(body),
    }),
    env, ctx,
  );
  await waitOnExecutionContext(ctx);
  return res;
}
const syncOk = async (token: string, body: unknown) => {
  const res = await sync(token, body);
  expect(res.status).toBe(200);
  return (await res.json()) as SyncBody;
};

beforeEach(async () => {
  await env.DB.batch([
    ...TABLE_NAMES.map((t) => env.DB.prepare(`DELETE FROM ${t}`)),
    env.DB.prepare("DELETE FROM sync_state"), env.DB.prepare("DELETE FROM auth_session"), env.DB.prepare("DELETE FROM app_user"),
  ]);
});

describe("POST /v1/sync", () => {
  it("pushes rows and returns them with a new cursor", async () => {
    const token = await signIn("a@example.com");
    const res = await syncOk(token, {
      cursor: 0,
      changes: { shelf_list: [list("l1", "Films", hlc(100))], item: [item("i1", "Heat", hlc(100), { rating: 4.5, pinned: true })] },
    });
    expect(res.accepted).toBe(2);
    expect(res.cursor).toBe(2);
    expect(res.hasMore).toBe(false);
    expect(res.changes.item![0]).toMatchObject({ id: "i1", title: "Heat", rating: 4.5, pinned: true, deleted: false });
    expect(res.changes.item![0]).not.toHaveProperty("user_id");
    // Nothing new after the cursor.
    expect((await syncOk(token, { cursor: res.cursor })).changes).toEqual({});
  });

  it("keeps the newest edit per row (last write wins on the HLC)", async () => {
    const token = await signIn("a@example.com");
    await syncOk(token, { changes: { item: [item("i1", "Heat", hlc(200))] } });
    // An older edit from another device loses...
    await syncOk(token, { changes: { item: [item("i1", "Heat (old)", hlc(150, 0, "bbbbbbbb"))] } });
    let all = await syncOk(token, { cursor: 0 });
    expect(all.changes.item![0]!.title).toBe("Heat");
    // ...a newer one wins, and the counter and node break ties within a millisecond.
    await syncOk(token, { changes: { item: [item("i1", "Heat (1995)", hlc(200, 1, "bbbbbbbb"))] } });
    all = await syncOk(token, { cursor: 0 });
    expect(all.changes.item).toHaveLength(1);
    expect(all.changes.item![0]!.title).toBe("Heat (1995)");
  });

  it("propagates deletes as tombstones, and a later edit beats an older delete", async () => {
    const a = await signIn("a@example.com");
    const first = await syncOk(a, { changes: { item: [item("i1", "Heat", hlc(100))] } });
    await syncOk(a, { changes: { item: [item("i1", "Heat", hlc(300), { deleted: true })] } });
    const after = await syncOk(a, { cursor: first.cursor });
    expect(after.changes.item![0]).toMatchObject({ id: "i1", deleted: true });
    // An edit made before the delete (offline device) does not bring the row back.
    await syncOk(a, { changes: { item: [item("i1", "Heat edited", hlc(250, 0, "bbbbbbbb"))] } });
    expect((await syncOk(a, { cursor: 0 })).changes.item![0]).toMatchObject({ deleted: true, title: "Heat" });
  });

  it("keeps users apart, even with the same row ids", async () => {
    const a = await signIn("a@example.com");
    const b = await signIn("b@example.com");
    await syncOk(a, { changes: { shelf_list: [list("l1", "A's list", hlc(100))] } });
    await syncOk(b, { changes: { shelf_list: [list("l1", "B's list", hlc(999))] } });
    expect((await syncOk(a, { cursor: 0 })).changes.shelf_list![0]!.name).toBe("A's list");
    expect((await syncOk(b, { cursor: 0 })).changes.shelf_list![0]!.name).toBe("B's list");

    // Deleting B's account leaves A's data alone.
    expect((await sync(b, undefined, "DELETE", "/v1/account")).status).toBe(200);
    expect((await sync(b, { cursor: 0 })).status).toBe(401);
    expect((await syncOk(a, { cursor: 0 })).changes.shelf_list).toHaveLength(1);
    expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM shelf_list").first<{ n: number }>()).toEqual({ n: 1 });
  });

  it("pages pulls across tables in server order", async () => {
    const token = await signIn("a@example.com");
    await syncOk(token, {
      changes: {
        shelf_list: [list("l1", "Films", hlc(1)), list("l2", "Books", hlc(1))],
        item: [item("i1", "One", hlc(1)), item("i2", "Two", hlc(1)), item("i3", "Three", hlc(1))],
      },
    });
    const seen: string[] = [];
    let cursor = 0;
    let pages = 0;
    for (;;) {
      const page = await syncOk(token, { cursor, limit: 2 });
      pages++;
      for (const rows of Object.values(page.changes)) seen.push(...rows.map((r) => r.id as string));
      cursor = page.cursor;
      if (!page.hasMore) break;
    }
    expect(pages).toBe(3);
    expect(seen).toEqual(["l1", "l2", "i1", "i2", "i3"]);
  });

  it("validates payloads", async () => {
    const token = await signIn("a@example.com");
    const bad = async (body: unknown) => (await sync(token, body)).status;
    expect(await bad({ changes: { item: [item("i1", "x", "not-an-hlc")] } })).toBe(400);
    expect(await bad({ changes: { item: [item("i1", "x", hlc(1), { status: "watching" })] } })).toBe(400);
    expect(await bad({ changes: { item: [item("i1", "x", hlc(1), { category: "todos" })] } })).toBe(400);
    expect(await bad({ changes: { item: [{ id: "i1" }] } })).toBe(400);
    expect(await bad({ cursor: -1 })).toBe(400);
    expect(await bad({ limit: 5000 })).toBe(400);
    const many = Array.from({ length: 501 }, (_, i) => item(`i${i}`, "x", hlc(1)));
    expect(await bad({ changes: { item: many } })).toBe(413);
    // Unknown fields are dropped, not stored.
    const ok = await syncOk(token, { changes: { item: [item("i1", "x", hlc(1), { user_id: "someone-else", server_version: 99 })] } });
    expect(ok.cursor).toBe(1);
  });
});
