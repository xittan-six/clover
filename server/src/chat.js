/**
 * Messages between Clover players who are friends.
 *
 * Every player has an Inbox of their own: who their friends are, who asked, who is blocked, and what is
 * waiting for them. A message is deleted here the moment their game says it has it, or after a week.
 * Only friends can send anything, and who sends is never taken from what was sent: it is the
 * account that signed in. Groups are in groups.js, and what is written in one goes through the same Inbox.
 *
 *   POST /chat/join      signed like looks are, answered with a pass for the two below
 *   GET  /chat/live      a WebSocket that everything but pictures goes over
 *   POST /chat/picture   a picture or GIF to a friend or a group
 *   POST /chat/open      a picture that is waiting for you
 */
import { DurableObject } from "cloudflare:workers";
import { MAX_MEMBERS } from "./groups.js";
import { Refused, UUID, body, raw, signedBy } from "./index.js";

const MAX_NAME = 24, MAX_GROUPS = 30, MAX_TEXT = 500, MAX_PICTURE = 1_500_000, MAX_FRAME = 4096;
const MAX_FRIENDS = 200, MAX_ASKING = 50, MAX_WAITING = 200, MAX_PICTURES = 20;
const PASS_MS = 24 * 3600_000, KEPT_MS = 7 * 24 * 3600_000;
/** How many of each a player may send in a minute and in a day. */
const LIMITS = { send: [40, 2000], picture: [8, 150], add: [10, 60], group: [5, 20], ask: [30, 100], change: [10, 100], groupSend: [30, 1000] };
const ID = /^[a-z0-9]{8,32}$/;

const inbox = (env, player) => env.INBOX.get(env.INBOX.idFromName(player));
const group = (env, id) => env.GROUP.get(env.GROUP.idFromName(id));

export async function chat(request, env, pathname) {
  if (request.method === "POST" && pathname === "/chat/join") {
    const sent = await body(request);
    await signedBy(sent, "clover-chat", "join", env);
    return Response.json({ pass: await inbox(env, sent.player).join(sent.player) });
  }
  const player = request.headers.get("X-Clover-Player") ?? "", pass = request.headers.get("X-Clover-Pass") ?? "";
  if (!UUID.test(player)) throw new Refused(400, "That is not an account id.");
  const mine = inbox(env, player);
  if (request.method === "GET" && pathname === "/chat/live") {
    if (request.headers.get("Upgrade")?.toLowerCase() !== "websocket") throw new Refused(426, "This is a WebSocket.");
    return mine.fetch(request);
  }
  if (!(await mine.passes(pass))) throw new Refused(401, "Sign in again.");
  if (request.method === "POST" && pathname === "/chat/picture") {
    const to = request.headers.get("X-Clover-To") ?? "", place = request.headers.get("X-Clover-Group"), id = request.headers.get("X-Clover-Id") ?? "";
    let text;
    try {
      text = clean(decodeURIComponent(request.headers.get("X-Clover-Text") ?? ""));
    } catch {
      throw new Refused(400, "That can't be read.");
    }
    if (!UUID.test(place ?? to) || !ID.test(id) || text === null) throw new Refused(400, "That can't be read.");
    const picture = await raw(request, MAX_PICTURE), type = kind(picture);
    if (!type) throw new Refused(415, "That isn't a PNG, JPG or GIF.");
    const { error } = await (place ? mine.sendGroup(place, id, text, { type, picture }) : mine.send(to, id, text, { type, picture }));
    if (error) throw new Refused(error === "slow" ? 429 : 409, error);
    return Response.json({ ok: true });
  }
  if (request.method === "POST" && pathname === "/chat/open") {
    const { from, id } = await body(request);
    if (typeof from !== "string" || typeof id !== "string") throw new Refused(400, "That can't be read.");
    const found = await mine.open(from, id);
    if (!found) throw new Refused(404, "That picture is gone.");
    return new Response(found.picture, { headers: { "Content-Type": found.type } });
  }
  throw new Refused(404, "Nothing here.");
}

/** By what is in it, never by what it says it is. */
function kind(b) {
  const is = (...start) => start.every((c, i) => b[i] === c);
  if (is(0x89, 0x50, 0x4e, 0x47)) return "image/png";
  if (is(0xff, 0xd8, 0xff)) return "image/jpeg";
  if (is(0x47, 0x49, 0x46, 0x38)) return "image/gif";
  return null;
}

/** One line of plain text, or null if it isn't text or is too long. */
function clean(text, most = MAX_TEXT) {
  if (typeof text !== "string") return null;
  const out = text.replace(/[\p{Cc}\u00a7\u202a-\u202e\u2066-\u2069]/gu, " ").trim();
  return [...out].length > most ? null : out;
}

async function digest(text) {
  return [...new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text)))].map((b) => b.toString(16).padStart(2, "0")).join("");
}

export class Inbox extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.recent = {};
    // Answered without waking this up, so an open game costs nothing while nobody writes.
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping", "pong"));
    // Asking about an account that never joined must not leave anything behind, so the tables are only made in join().
    this.joined = this.sql.exec("SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'me'").toArray().length > 0;
  }

  // ── signing in ─────────────────────────────────────────────────────────────

  async join(player) {
    if (!this.joined) {
      this.sql.exec("CREATE TABLE me (id INTEGER PRIMARY KEY, player TEXT NOT NULL, closed INTEGER NOT NULL DEFAULT 0)");
      this.sql.exec("CREATE TABLE passes (pass TEXT PRIMARY KEY, until INTEGER NOT NULL)");
      // friend, asked (by you), asking (them), blocked
      this.sql.exec("CREATE TABLE people (player TEXT PRIMARY KEY, state TEXT NOT NULL)");
      this.sql.exec("CREATE TABLE waiting (sender TEXT NOT NULL, id TEXT NOT NULL, at INTEGER NOT NULL, text TEXT NOT NULL, type TEXT, picture BLOB, place TEXT, PRIMARY KEY (sender, id))");
      // in, asked (by a friend, in "by"); view is what the group last said about itself
      this.sql.exec("CREATE TABLE groups (id TEXT PRIMARY KEY, state TEXT NOT NULL, by TEXT, n INTEGER NOT NULL, view TEXT NOT NULL)");
      this.sql.exec("CREATE TABLE used (kind TEXT PRIMARY KEY, day INTEGER NOT NULL, n INTEGER NOT NULL)");
      this.sql.exec("INSERT INTO me (id, player) VALUES (1, ?)", player);
      this.joined = true;
    }
    const pass = [...crypto.getRandomValues(new Uint8Array(32))].map((b) => b.toString(16).padStart(2, "0")).join("");
    this.sql.exec("DELETE FROM passes WHERE until < ?", Date.now());
    this.sql.exec("DELETE FROM passes WHERE pass NOT IN (SELECT pass FROM passes ORDER BY until DESC LIMIT 3)");
    this.sql.exec("INSERT INTO passes (pass, until) VALUES (?, ?)", await digest(pass), Date.now() + PASS_MS);
    return pass;
  }

  async passes(pass) {
    if (!this.joined || !pass) return false;
    return this.sql.exec("SELECT 1 FROM passes WHERE pass = ? AND until > ?", await digest(pass), Date.now()).toArray().length > 0;
  }

  get player() {
    return this.sql.exec("SELECT player FROM me").one().player;
  }

  state(who) {
    return this.sql.exec("SELECT state FROM people WHERE player = ?", who).toArray()[0]?.state ?? null;
  }

  put(who, state) {
    if (state) this.sql.exec("INSERT INTO people (player, state) VALUES (?1, ?2) ON CONFLICT (player) DO UPDATE SET state = ?2", who, state);
    else this.sql.exec("DELETE FROM people WHERE player = ?", who);
  }

  count(state) {
    return this.sql.exec("SELECT COUNT(*) AS n FROM people WHERE state = ?", state).one().n;
  }

  /** Whether one more of these is fine, and counts it if so. */
  allowed(kind) {
    const [minute, most] = LIMITS[kind], now = Date.now(), day = Math.floor(now / 86400_000);
    const lately = (this.recent[kind] ?? []).filter((t) => now - t < 60_000);
    const used = this.sql.exec("SELECT day, n FROM used WHERE kind = ?", kind).toArray()[0];
    const n = used?.day === day ? used.n : 0;
    if (lately.length >= minute || n >= most) return false;
    this.recent[kind] = [...lately, now];
    this.sql.exec("INSERT INTO used (kind, day, n) VALUES (?1, ?2, ?3) ON CONFLICT (kind) DO UPDATE SET day = ?2, n = ?3", kind, day, n + 1);
    return true;
  }

  // ── the game's connection ──────────────────────────────────────────────────

  async fetch(request) {
    if (!(await this.passes(request.headers.get("X-Clover-Pass") ?? ""))) return Response.json({ error: "Sign in again." }, { status: 401 });
    for (const old of this.ctx.getWebSockets()) old.close(4000, "Opened somewhere else");
    const { 0: client, 1: server } = new WebSocketPair();
    this.ctx.acceptWebSocket(server);
    server.send(JSON.stringify({
      t: "hello",
      closed: !!this.sql.exec("SELECT closed FROM me").one().closed,
      people: Object.fromEntries(this.sql.exec("SELECT player, state FROM people").toArray().map((p) => [p.player, p.state])),
      groups: this.sql.exec("SELECT * FROM groups").toArray().map(told),
    }));
    for (const m of this.sql.exec("SELECT sender, id, at, text, type, place FROM waiting ORDER BY at").toArray()) server.send(JSON.stringify(shown(m)));
    return new Response(null, { status: 101, webSocket: client });
  }

  tell(message) {
    const text = JSON.stringify(message);
    for (const socket of this.ctx.getWebSockets()) {
      try {
        socket.send(text);
      } catch {
        // It is closing. What waits for the player is sent again when they are back.
      }
    }
  }

  async webSocketMessage(socket, data) {
    let m;
    try {
      if (typeof data !== "string" || data.length > MAX_FRAME) throw 0;
      m = JSON.parse(data);
      if (!m || typeof m !== "object") throw 0;
    } catch {
      return socket.close(1008, "That can't be read.");
    }
    const who = typeof m.who === "string" && UUID.test(m.who) && m.who !== this.player ? m.who : null;
    if (m.t === "got") {
      if (who && typeof m.id === "string") this.sql.exec("DELETE FROM waiting WHERE sender = ? AND id = ?", who, m.id);
    } else if (m.t === "closed") {
      this.sql.exec("UPDATE me SET closed = ?", m.on ? 1 : 0);
    } else if (String(m.t).startsWith("group")) {
      await this.grouped(m, who);
    } else if (!who) {
      this.tell({ t: "no", what: String(m.t).slice(0, 10), why: "who" });
    } else if (m.t === "send") {
      const id = typeof m.id === "string" && ID.test(m.id) ? m.id : null, text = clean(m.text);
      const { error, there } = id && text ? await this.send(who, id, text, null) : { error: "unreadable" };
      this.tell({ t: "sent", who, id: m.id, error, there });
    } else if (m.t === "add") {
      await this.add(who);
    } else if (m.t === "remove" || m.t === "block" || m.t === "unblock") {
      const was = this.state(who);
      if (m.t === "unblock" && was !== "blocked") return;
      this.put(who, m.t === "block" ? "blocked" : null);
      this.sql.exec(`DELETE FROM waiting WHERE sender = ?${m.t === "block" ? "" : " AND place IS NULL"}`, who);
      this.tell({ t: "person", who, state: this.state(who) });
      if (was && was !== "blocked") await inbox(this.env, who).left(this.player);
      if (m.t === "block") for (const { id } of this.sql.exec("SELECT id FROM groups WHERE state = 'asked' AND by = ?", who).toArray()) await this.leave(id);
    }
  }

  async webSocketClose(socket, code) {
    try {
      socket.close(code === 1005 || code === 1006 ? 1000 : code);
    } catch {
      // Already closed.
    }
  }

  // ── friends ────────────────────────────────────────────────────────────────

  async add(who) {
    const was = this.state(who);
    const no = (why) => this.tell({ t: "no", what: "add", who, why });
    if (was === "friend") return;
    if (this.count("friend") + this.count("asked") >= MAX_FRIENDS) return no("full");
    if (!this.allowed("add")) return no("slow");
    // Written down before asking, so two players who ask each other at once both find the other's.
    this.put(who, was === "asking" ? "friend" : "asked");
    const answer = await inbox(this.env, who).asked(this.player, was === "asking");
    if (answer === "friend") this.put(who, "friend");
    else if (answer !== "asked") {
      this.put(who, null);
      this.tell({ t: "person", who, state: null });
      return no(answer);
    }
    this.tell({ t: "person", who, state: this.state(who) });
  }

  /** Another player wants to be friends, or says yes. */
  asked(who, yes) {
    if (!this.joined) return "none";
    const was = this.state(who);
    // Being blocked is not something the other player is told.
    if (was === "blocked") return "asked";
    if (was === "friend" || was === "asked") {
      this.put(who, "friend");
      if (was !== "friend") this.tell({ t: "person", who, state: "friend" });
      return "friend";
    }
    if (yes) return "gone";
    if (was === "asking") return "asked";
    if (this.sql.exec("SELECT closed FROM me").one().closed) return "closed";
    if (this.count("asking") >= MAX_ASKING) return "full";
    this.put(who, "asking");
    this.tell({ t: "person", who, state: "asking" });
    return "asked";
  }

  left(who) {
    if (!this.joined) return;
    const was = this.state(who);
    if (!was || was === "blocked") return;
    this.put(who, null);
    this.tell({ t: "person", who, state: null });
  }

  // ── groups ─────────────────────────────────────────────────────────────────

  place(id) {
    return this.sql.exec("SELECT * FROM groups WHERE id = ?", id).toArray()[0] ?? null;
  }

  async grouped(m, who) {
    const no = (why) => this.tell({ t: "no", what: m.t, who, why });
    if (m.t === "groupMake") {
      const name = clean(m.name, MAX_NAME), friends = Array.isArray(m.friends) ? [...new Set(m.friends)].filter((f) => typeof f === "string" && this.state(f) === "friend") : [];
      if (!name || friends.length >= MAX_MEMBERS) return no("unreadable");
      if (this.sql.exec("SELECT COUNT(*) AS n FROM groups").one().n >= MAX_GROUPS) return no("groups");
      if (!this.allowed("group")) return no("slow");
      const id = crypto.randomUUID();
      const view = await group(this.env, id).make(id, name, this.player);
      this.sql.exec("INSERT INTO groups (id, state, n, view) VALUES (?, 'in', ?, ?)", id, view.n, JSON.stringify(view));
      this.tell({ t: "group", id, group: told(this.place(id)), made: true });
      for (const f of friends) await this.askInto(id, f);
      return;
    }
    const id = typeof m.group === "string" && UUID.test(m.group) ? m.group : null, mine = id && this.place(id);
    if (m.t === "groupSend") {
      const mid = typeof m.id === "string" && ID.test(m.id) ? m.id : null, text = clean(m.text);
      const { error, there } = mid && text && id ? await this.sendGroup(id, mid, text, null) : { error: "unreadable" };
      return this.tell({ t: "sent", group: m.group, id: m.id, error, there });
    }
    if (!mine) return;
    if (m.t === "groupLeave") return this.leave(id);
    if (m.t === "groupJoin") {
      if (mine.state === "in") return;
      // Written down first: the group tells everyone, this player too, before it answers.
      this.sql.exec("UPDATE groups SET state = 'in', by = NULL WHERE id = ?", id);
      if (!(await group(this.env, id).join(this.player))) {
        this.group(id, null);
        no("over");
      }
      return;
    }
    if (mine.state !== "in") return;
    if (m.t === "groupAsk") {
      if (who) await this.askInto(id, who);
    } else if (m.t === "groupKick") {
      if (who) await group(this.env, id).kick(this.player, who);
    } else if (m.t === "groupName") {
      const name = clean(m.name, MAX_NAME);
      if (!name) return no("unreadable");
      if (!this.allowed("change")) return no("slow");
      await group(this.env, id).rename(this.player, name);
    }
  }

  async leave(id) {
    this.group(id, null);
    await group(this.env, id).leave(this.player);
  }

  async askInto(id, who) {
    const error = this.state(who) !== "friend" ? "friend" : !this.allowed("ask") ? "slow" : await group(this.env, id).ask(this.player, who);
    if (error && error !== "there") this.tell({ t: "no", what: "groupAsk", who, why: error });
  }

  /** A friend asks this player into a group. Answers what is in the way, if something is. */
  invited(id, view, by) {
    if (!this.joined || this.state(by) !== "friend") return "friend";
    if (this.sql.exec("SELECT COUNT(*) AS n FROM groups").one().n >= MAX_GROUPS) return "groups";
    this.sql.exec("INSERT OR REPLACE INTO groups (id, state, by, n, view) VALUES (?, 'asked', ?, ?, ?)", id, by, view.n, JSON.stringify(view));
    this.tell({ t: "group", id, group: told(this.place(id)) });
    return null;
  }

  /** The group changed, or this player isn't in it any more. */
  group(id, view) {
    const mine = this.joined && this.place(id);
    if (!mine || (view && view.n <= mine.n)) return;
    if (view) this.sql.exec("UPDATE groups SET n = ?, view = ? WHERE id = ?", view.n, JSON.stringify(view), id);
    else {
      this.sql.exec("DELETE FROM groups WHERE id = ?", id);
      this.sql.exec("DELETE FROM waiting WHERE place = ?", id);
    }
    this.tell({ t: "group", id, group: view ? told(this.place(id)) : null });
  }

  async sendGroup(id, message, text, picture) {
    if (this.place(id)?.state !== "in") return { error: "gone" };
    if (!this.allowed(picture ? "picture" : "groupSend")) return { error: "slow" };
    return group(this.env, id).post(this.player, message, text, picture);
  }

  // ── messages ───────────────────────────────────────────────────────────────

  async send(to, id, text, picture) {
    if (this.state(to) !== "friend") return { error: "friend" };
    if (!this.allowed(picture ? "picture" : "send")) return { error: "slow" };
    return inbox(this.env, to).deliver(this.player, id, text, picture);
  }

  /** From a friend, or from anyone in a group you are in, unless you blocked them. */
  async deliver(from, id, text, picture, place = null) {
    if (!this.joined || (place ? this.place(place)?.state !== "in" || this.state(from) === "blocked" : this.state(from) !== "friend")) return { error: "friend" };
    const { n, pictures } = this.sql.exec("SELECT COUNT(*) AS n, COUNT(type) AS pictures FROM waiting").one();
    if (n >= MAX_WAITING || (picture && pictures >= MAX_PICTURES)) return { error: "full" };
    const at = Date.now();
    this.sql.exec("INSERT OR IGNORE INTO waiting (sender, id, at, text, type, picture, place) VALUES (?, ?, ?, ?, ?, ?, ?)",
      from, id, at, text, picture?.type ?? null, picture?.picture ?? null, place);
    if ((await this.ctx.storage.getAlarm()) === null) await this.ctx.storage.setAlarm(at + KEPT_MS);
    this.tell(shown({ sender: from, id, at, text, type: picture?.type ?? null, place }));
    return { there: this.ctx.getWebSockets().length > 0 };
  }

  open(from, id) {
    const found = this.sql.exec("SELECT type, picture FROM waiting WHERE sender = ? AND id = ? AND type IS NOT NULL", from, id).toArray()[0];
    return found ? { type: found.type, picture: found.picture } : null;
  }

  async alarm() {
    this.sql.exec("DELETE FROM waiting WHERE at <= ?", Date.now() - KEPT_MS);
    const { next } = this.sql.exec("SELECT MIN(at) AS next FROM waiting").one();
    if (next !== null) await this.ctx.storage.setAlarm(next + KEPT_MS);
  }
}

function told({ id, state, by, view }) {
  return { id, state, by, ...JSON.parse(view) };
}

function shown({ sender, id, at, text, type, place }) {
  return { t: "message", who: sender, group: place ?? undefined, id, at, text, picture: type ?? undefined };
}
