/**
 * A group of players who write to each other. It knows who is in it and who was asked, and passes
 * messages on to everyone's Inbox; none are kept here. Nobody is in a group before they said yes,
 * and only a friend can ask them. The oldest member runs it: they can rename it and remove people.
 */
import { DurableObject } from "cloudflare:workers";

export const MAX_MEMBERS = 16;

export class Group extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    // Asking about a group that never was must not leave anything behind.
    this.made = this.sql.exec("SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'info'").toArray().length > 0;
  }

  make(id, name, owner) {
    this.sql.exec("CREATE TABLE info (one INTEGER PRIMARY KEY, id TEXT NOT NULL, name TEXT NOT NULL, owner TEXT NOT NULL, n INTEGER NOT NULL)");
    // state: in, asked
    this.sql.exec("CREATE TABLE members (player TEXT PRIMARY KEY, state TEXT NOT NULL, at INTEGER NOT NULL)");
    this.sql.exec("INSERT INTO info (one, id, name, owner, n) VALUES (1, ?, ?, ?, 1)", id, name, owner);
    this.sql.exec("INSERT INTO members (player, state, at) VALUES (?, 'in', ?)", owner, Date.now());
    this.made = true;
    return this.view();
  }

  /** What everyone in it may know. n goes up with every change, so an old one that comes late is told apart. */
  view() {
    const { name, owner, n } = this.sql.exec("SELECT name, owner, n FROM info").one();
    return { name, owner, n, members: Object.fromEntries(this.sql.exec("SELECT player, state FROM members ORDER BY at, player").toArray().map((m) => [m.player, m.state])) };
  }

  state(who) {
    return this.made ? (this.sql.exec("SELECT state FROM members WHERE player = ?", who).toArray()[0]?.state ?? null) : null;
  }

  inbox(who) {
    return this.env.INBOX.get(this.env.INBOX.idFromName(who));
  }

  async changed() {
    this.sql.exec("UPDATE info SET n = n + 1");
    const id = this.sql.exec("SELECT id FROM info").one().id, view = this.view();
    await Promise.allSettled(Object.keys(view.members).map((who) => this.inbox(who).group(id, view)));
  }

  /** Someone in it asks a friend of theirs. */
  async ask(by, who) {
    if (this.state(by) !== "in") return "gone";
    if (this.state(who)) return "there";
    if (this.sql.exec("SELECT COUNT(*) AS n FROM members").one().n >= MAX_MEMBERS) return "full";
    this.sql.exec("INSERT INTO members (player, state, at) VALUES (?, 'asked', ?)", who, Date.now());
    const id = this.sql.exec("SELECT id FROM info").one().id, error = await this.inbox(who).invited(id, this.view(), by);
    if (error) this.sql.exec("DELETE FROM members WHERE player = ? AND state = 'asked'", who);
    else if (this.state(who)) await this.changed();
    return error;
  }

  async join(who) {
    if (this.state(who) !== "asked") return this.state(who) === "in";
    this.sql.exec("UPDATE members SET state = 'in', at = ? WHERE player = ?", Date.now(), who);
    await this.changed();
    return true;
  }

  /** Leaves, or says no. */
  async leave(who) {
    if (!this.state(who)) return;
    this.sql.exec("DELETE FROM members WHERE player = ?", who);
    const next = this.sql.exec("SELECT player FROM members WHERE state = 'in' ORDER BY at, player LIMIT 1").toArray()[0];
    if (next) {
      this.sql.exec("UPDATE info SET owner = ?1 WHERE owner = ?2", next.player, who);
      return this.changed();
    }
    // Nobody is left to be in it with.
    const id = this.sql.exec("SELECT id FROM info").one().id, asked = this.sql.exec("SELECT player FROM members").toArray();
    this.made = false;
    await this.ctx.storage.deleteAll();
    await Promise.allSettled(asked.map((m) => this.inbox(m.player).group(id, null)));
  }

  owns(who) {
    return this.made && this.sql.exec("SELECT owner FROM info").one().owner === who;
  }

  async kick(by, who) {
    if (!this.owns(by) || by === who || !this.state(who)) return;
    const id = this.sql.exec("SELECT id FROM info").one().id;
    this.sql.exec("DELETE FROM members WHERE player = ?", who);
    await this.inbox(who).group(id, null);
    await this.changed();
  }

  async rename(by, name) {
    if (!this.owns(by)) return;
    this.sql.exec("UPDATE info SET name = ?", name);
    await this.changed();
  }

  async post(from, id, text, picture) {
    if (this.state(from) !== "in") return { error: "gone" };
    const group = this.sql.exec("SELECT id FROM info").one().id;
    const others = this.sql.exec("SELECT player FROM members WHERE state = 'in' AND player <> ?", from).toArray();
    if (!others.length) return { error: "alone" };
    const answers = await Promise.allSettled(others.map((m) => this.inbox(m.player).deliver(from, id, text, picture, group)));
    return { there: answers.some((a) => a.value?.there) };
  }
}
