// KitsuTube server: watching together and moving settings to another phone.
// It keeps no names, accounts or addresses: a room holds a video id and a
// position, a settings slot holds the mod's own switches.

const LETTERS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
const GUESTS = 3; // with the host, four
const DAY = 24 * 3600 * 1000;

function code(length) {
  const bytes = crypto.getRandomValues(new Uint8Array(length));
  return Array.from(bytes, (b) => LETTERS[b % LETTERS.length]).join("");
}

const json = (body, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } });
const no = (status, why) => json({ error: why }, status);

async function body(request) {
  const text = await request.text();
  if (text.length > 4096) return null;
  try {
    const value = JSON.parse(text);
    return value && typeof value === "object" && !Array.isArray(value) ? value : null;
  } catch {
    return null;
  }
}

/** Only the mod's own kind of switches: small names, yes-or-no or small numbers. */
function settings(value) {
  const entries = Object.entries(value);
  if (entries.length > 40) return false;
  return entries.every(
    ([key, v]) => /^[a-z_]{1,24}$/.test(key) && key !== "pin" && (typeof v === "boolean" || Number.isInteger(v)),
  );
}

async function sweep(db, now) {
  await db.batch([
    db.prepare("DELETE FROM rooms WHERE updated < ?").bind(now - DAY),
    db.prepare("DELETE FROM members WHERE seen < ?").bind(now - DAY),
    db.prepare("DELETE FROM settings WHERE created < ?").bind(now - 7 * DAY),
  ]);
}

async function full(db, table, limit) {
  const row = await db.prepare(`SELECT COUNT(*) AS n FROM ${table}`).first();
  return row.n >= limit;
}

async function guests(db, room, now) {
  const row = await db.prepare("SELECT COUNT(*) AS n FROM members WHERE code = ? AND seen > ?")
    .bind(room, now - 20000).first();
  return row.n;
}

export default {
  async fetch(request, env) {
    const db = env.DB;
    const url = new URL(request.url);
    const [kind, id, extra] = url.pathname.split("/").filter(Boolean);
    const now = Date.now();
    if (extra || (id && !/^[A-Z2-9]{6,8}$/.test(id))) return no(404, "not found");

    if (kind === "room" && !id && request.method === "POST") {
      await sweep(db, now);
      if (await full(db, "rooms", 500)) return no(503, "busy");
      const room = code(6), key = code(24);
      await db.prepare("INSERT INTO rooms (code, key, video, position, playing, updated) VALUES (?, ?, '', 0, 0, ?)")
        .bind(room, key, now).run();
      return json({ code: room, key });
    }

    if (kind === "room" && id) {
      const room = await db.prepare("SELECT * FROM rooms WHERE code = ?").bind(id).first();
      if (!room) return no(404, "no such room");
      const host = request.headers.get("x-key") === room.key;

      if (request.method === "PUT") {
        const value = await body(request);
        if (!host || !value) return no(403, "not the host");
        const video = /^[A-Za-z0-9_-]{11}$/.test(value.video) ? value.video : "";
        const position = Number.isInteger(value.position) && value.position >= 0 ? value.position : 0;
        await db.prepare("UPDATE rooms SET video = ?, position = ?, playing = ?, updated = ? WHERE code = ?")
          .bind(video, position, value.playing ? 1 : 0, now, id).run();
        return json({ guests: await guests(db, id, now) });
      }

      if (request.method === "GET") {
        const member = url.searchParams.get("member") || "";
        if (!/^[A-Z2-9]{8}$/.test(member)) return no(400, "member");
        const mine = await db.prepare("SELECT seen FROM members WHERE code = ? AND member = ?")
          .bind(id, member).first();
        const here = await guests(db, id, now);
        if ((!mine || mine.seen <= now - 20000) && here >= GUESTS) return no(403, "full");
        // written only now and then: a poll every two seconds need not be one write each
        if (!mine || mine.seen < now - 8000) {
          await db.prepare("INSERT OR REPLACE INTO members (code, member, seen) VALUES (?, ?, ?)")
            .bind(id, member, now).run();
        }
        return json({
          video: room.video, position: room.position, playing: !!room.playing, age: now - room.updated,
        });
      }

      if (request.method === "DELETE" && host) {
        await db.batch([
          db.prepare("DELETE FROM rooms WHERE code = ?").bind(id),
          db.prepare("DELETE FROM members WHERE code = ?").bind(id),
        ]);
        return json({});
      }
    }

    if (kind === "settings" && !id && request.method === "POST") {
      const value = await body(request);
      if (!value || !settings(value)) return no(400, "settings");
      await sweep(db, now);
      if (await full(db, "settings", 2000)) return no(503, "busy");
      const slot = code(8);
      await db.prepare("INSERT INTO settings (code, data, created) VALUES (?, ?, ?)")
        .bind(slot, JSON.stringify(value), now).run();
      return json({ code: slot });
    }

    if (kind === "settings" && id && request.method === "GET") {
      const row = await db.prepare("SELECT data FROM settings WHERE code = ? AND created > ?")
        .bind(id, now - 7 * DAY).first();
      return row ? new Response(row.data, { headers: { "content-type": "application/json" } }) : no(404, "no such code");
    }

    return no(404, "not found");
  },
};
