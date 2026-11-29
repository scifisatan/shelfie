// SQLDelight web-worker-driver protocol implementation on top of @sqlite.org/sqlite-wasm.
//
// Request:  { id, action: "exec" | "begin_transaction" | "end_transaction" | "rollback_transaction", sql?, params? }
// Response: { id, results: { values: any[][] } }  or  { id, error }
//
// Storage: the "opfs-sahpool" VFS persists the DB in the Origin Private File System and does
// NOT require COOP/COEP headers. If OPFS is unavailable (e.g. some private windows), we fall
// back to an in-memory database so the app still runs.
import sqlite3InitModule from "@sqlite.org/sqlite-wasm";

const DB_FILE = "/shelfie.sqlite3";

async function openDatabase() {
  const sqlite3 = await sqlite3InitModule();
  try {
    const pool = await sqlite3.installOpfsSAHPoolVfs({ name: "shelfie-sahpool" });
    const db = new pool.OpfsSAHPoolDb(DB_FILE);
    console.info("[shelfie-sqlite] using OPFS (opfs-sahpool)", sqlite3.version.libVersion);
    return db;
  } catch (e) {
    console.warn("[shelfie-sqlite] OPFS unavailable, falling back to in-memory DB", e);
    return new sqlite3.oo1.DB(":memory:", "c");
  }
}

const ready = openDatabase();

function normalize(value) {
  // sqlite-wasm may return BigInt for 64-bit integers; SQLDelight's wasm cursor expects JS numbers.
  return typeof value === "bigint" ? Number(value) : value;
}

function exec(db, sql, params) {
  const rows = db.exec({
    sql,
    bind: params && params.length ? params : undefined,
    rowMode: "array",
    returnValue: "resultRows",
  });
  return { values: rows.map((row) => row.map(normalize)) };
}

async function handle(data) {
  const db = await ready;
  switch (data && data.action) {
    case "exec":
      if (!data.sql) throw new Error("exec: Missing query string");
      return exec(db, data.sql, data.params);
    case "begin_transaction":
      return exec(db, "BEGIN TRANSACTION;");
    case "end_transaction":
      return exec(db, "END TRANSACTION;");
    case "rollback_transaction":
      return exec(db, "ROLLBACK TRANSACTION;");
    default:
      throw new Error(`Unsupported action: ${data && data.action}`);
  }
}

// Serialize requests so transactions are never interleaved.
let queue = Promise.resolve();
self.onmessage = (event) => {
  const data = event.data;
  queue = queue.then(() =>
    handle(data)
      .then((results) => postMessage({ id: data.id, results }))
      .catch((err) => postMessage({ id: data.id, error: { message: String(err && err.message ? err.message : err), name: err && err.name } })),
  );
};
