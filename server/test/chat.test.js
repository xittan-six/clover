import assert from "node:assert/strict";
import { generateKeyPairSync, randomBytes, sign } from "node:crypto";
import { after, before, test } from "node:test";
import { fileURLToPath } from "node:url";
import { unstable_startWorker as startWorker } from "wrangler";

const mojang = generateKeyPairSync("rsa", { modulusLength: 2048 }), own = generateKeyPairSync("rsa", { modulusLength: 2048 });
const spki = (pair) => pair.publicKey.export({ type: "spki", format: "der" });
const someone = () => { const h = randomBytes(16).toString("hex"); return `${h.slice(0, 8)}-${h.slice(8, 12)}-4${h.slice(13, 16)}-8${h.slice(17, 20)}-${h.slice(20)}`; };
const GIF = Buffer.concat([Buffer.from("GIF89a"), randomBytes(400_000)]);

let worker, url;
before(async () => {
  worker = await startWorker({
    config: fileURLToPath(new URL("../wrangler.jsonc", import.meta.url)),
    bindings: { TEST_KEY: { type: "plain_text", value: spki(mojang).toString("base64") } },
    dev: { persist: false, server: { port: 0 }, inspector: false, logLevel: "error" },
  });
  await worker.ready;
  url = await worker.url;
});
after(() => worker.dispose());

function signed(player, { purpose = "clover-chat", claim = player } = {}) {
  const time = Date.now(), expires = time + 3600_000, key = spki(own), head = Buffer.alloc(24);
  Buffer.from(player.replaceAll("-", ""), "hex").copy(head);
  head.writeBigInt64BE(BigInt(expires), 16);
  return {
    player: claim, time, key: key.toString("base64"), keyExpires: expires,
    signature: sign("sha256", Buffer.from(`${purpose}\n${claim}\n${time}\njoin`), own.privateKey).toString("base64"),
    keySignature: sign("sha1", Buffer.concat([head, key]), mojang.privateKey).toString("base64"),
  };
}
const post = (path, body, headers = {}) => worker.fetch(`http://clover${path}`, { method: "POST", body, headers });
const join = async (player) => (await (await post("/chat/join", JSON.stringify(signed(player)))).json()).pass;

/** A player's game: what it was told, and a wait for the next thing of a kind. */
async function game(player = someone(), pass) {
  pass ??= await join(player);
  const answer = await worker.fetch("http://clover/chat/live", { headers: { Upgrade: "websocket", "X-Clover-Player": player, "X-Clover-Pass": pass } });
  assert.equal(answer.status, 101);
  const socket = answer.webSocket, got = [], waits = [];
  socket.accept();
  socket.addEventListener("message", (e) => {
    const m = e.data === "pong" ? { t: "pong" } : JSON.parse(e.data), i = waits.findIndex((w) => w.t === m.t);
    if (i >= 0) waits.splice(i, 1)[0].done(m);
    else got.push(m);
  });
  const me = {
    player, pass, got, headers: { "X-Clover-Player": player, "X-Clover-Pass": pass },
    say: (m) => socket.send(typeof m === "string" ? m : JSON.stringify(m)),
    next: (t) => {
      const i = got.findIndex((m) => m.t === t);
      if (i >= 0) return Promise.resolve(got.splice(i, 1)[0]);
      return new Promise((done, fail) => { waits.push({ t, done }); setTimeout(() => fail(new Error(`no ${t}, only ${JSON.stringify(got)}`)), 4000).unref(); });
    },
    leave: () => socket.close(1000),
  };
  me.hello = await me.next("hello");
  return me;
}
async function friends() {
  const a = await game(), b = await game();
  a.say({ t: "add", who: b.player });
  assert.equal((await a.next("person")).state, "asked");
  assert.deepEqual(await b.next("person"), { t: "person", who: a.player, state: "asking" });
  b.say({ t: "add", who: a.player });
  assert.equal((await b.next("person")).state, "friend");
  assert.equal((await a.next("person")).state, "friend");
  return [a, b];
}
const quiet = () => new Promise((r) => setTimeout(r, 300));

test("only the account's owner gets in", async () => {
  const anna = someone(), ben = someone();
  assert.equal((await post("/chat/join", JSON.stringify(signed(anna, { claim: ben })))).status, 401, "another account");
  assert.equal((await post("/chat/join", JSON.stringify(signed(anna, { purpose: "clover-looks" })))).status, 401, "a signature for looks");
  const live = (pass) => worker.fetch("http://clover/chat/live", { headers: { Upgrade: "websocket", "X-Clover-Player": ben, "X-Clover-Pass": pass } });
  assert.equal((await live("nope")).status, 401, "never joined");
  await join(ben);
  assert.equal((await live(await join(anna))).status, 401, "another player's pass");
  assert.equal((await post("/chat/open", "{}", { "X-Clover-Player": ben, "X-Clover-Pass": "x" })).status, 401);
});

test("friends write to each other, and a message is gone once it is had", async () => {
  const [a, b] = await friends();
  a.say({ t: "send", who: b.player, id: "aaaaaaaa1", text: "  hi\nthere \u00a7c\u202e " });
  assert.deepEqual(await a.next("sent"), { t: "sent", who: b.player, id: "aaaaaaaa1", there: true });
  const m = await b.next("message");
  assert.deepEqual([m.who, m.id, m.text, m.picture], [a.player, "aaaaaaaa1", "hi there  c", undefined]);
  // Not had yet, so it comes again; then it doesn't.
  let again = await game(b.player, b.pass);
  assert.equal((await again.next("message")).id, "aaaaaaaa1");
  assert.equal(again.hello.people[a.player], "friend");
  again.say({ t: "got", who: a.player, id: "aaaaaaaa1" });
  await quiet();
  again = await game(b.player, b.pass);
  await quiet();
  assert.equal(again.got.length, 0);
});

test("a message waits for someone who is away", async () => {
  const [a, b] = await friends();
  b.leave();
  await quiet();
  a.say({ t: "send", who: b.player, id: "aaaaaaaa2", text: "later" });
  assert.equal((await a.next("sent")).there, false);
  assert.equal((await (await game(b.player, b.pass)).next("message")).text, "later");
});

test("strangers can't write, send pictures or say yes for someone", async () => {
  const a = await game(), b = await game();
  a.say({ t: "send", who: b.player, id: "aaaaaaaa3", text: "hi" });
  assert.equal((await a.next("sent")).error, "friend");
  a.say({ t: "add", who: b.player });
  await b.next("person");
  a.say({ t: "send", who: b.player, id: "aaaaaaaa4", text: "hi" });
  assert.equal((await a.next("sent")).error, "friend", "asking is not enough");
  assert.equal((await post("/chat/picture", GIF, { ...a.headers, "X-Clover-To": b.player, "X-Clover-Id": "aaaaaaaa5" })).status, 409);
  await quiet();
  assert.equal(b.got.length, 0);
  a.say({ t: "add", who: someone() });
  assert.equal((await a.next("no")).why, "none", "no Clover");
  b.say({ t: "closed", on: true });
  await quiet();
  const c = await game();
  c.say({ t: "add", who: b.player });
  assert.equal((await c.next("no")).why, "closed");
});

test("asking each other at once makes friends", async () => {
  const a = await game(), b = await game();
  a.say({ t: "add", who: b.player });
  b.say({ t: "add", who: a.player });
  await quiet();
  assert.equal(a.got.filter((m) => m.t === "person").at(-1).state, "friend");
  assert.equal(b.got.filter((m) => m.t === "person").at(-1).state, "friend");
});

test("blocking ends it without saying so", async () => {
  const [a, b] = await friends();
  b.say({ t: "block", who: a.player });
  assert.equal((await b.next("person")).state, "blocked");
  assert.equal((await a.next("person")).state, null);
  a.say({ t: "add", who: b.player });
  assert.equal((await a.next("person")).state, "asked");
  a.say({ t: "send", who: b.player, id: "aaaaaaaa6", text: "hi" });
  assert.equal((await a.next("sent")).error, "friend");
  await quiet();
  assert.equal(b.got.length, 0);
  b.say({ t: "unblock", who: a.player });
  assert.equal((await b.next("person")).state, null);
});

test("pictures reach a friend whole, and only them", async () => {
  const [a, b] = await friends(), c = await game();
  const send = (body, id, extra = {}) => post("/chat/picture", body, { ...a.headers, "X-Clover-To": b.player, "X-Clover-Id": id, ...extra });
  assert.equal((await send(GIF, "aaaaaaaa7", { "X-Clover-Text": encodeURIComponent("look é") })).status, 200);
  const m = await b.next("message");
  assert.deepEqual([m.text, m.picture], ["look é", "image/gif"]);
  const open = (who) => post("/chat/open", JSON.stringify({ from: a.player, id: "aaaaaaaa7" }), who.headers);
  const got = await open(b);
  assert.equal(got.headers.get("content-type"), "image/gif");
  assert.ok(Buffer.from(await got.arrayBuffer()).equals(GIF));
  assert.equal((await open(c)).status, 404);
  b.say({ t: "got", who: a.player, id: "aaaaaaaa7" });
  await quiet();
  assert.equal((await open(b)).status, 404);
  assert.equal((await send(Buffer.from("<html>"), "aaaaaaaa8")).status, 415);
  assert.equal((await send(Buffer.concat([GIF, GIF, GIF, GIF]), "aaaaaaaa9")).status, 413);
});

test("too much at once is held back, and nonsense is dropped", async () => {
  const [a, b] = await friends();
  a.say("ping");
  await a.next("pong");
  for (let i = 0; i < 41; i++) a.say({ t: "send", who: b.player, id: `bbbbbbbb${i}`, text: "x" });
  const answers = [];
  for (let i = 0; i < 41; i++) answers.push((await a.next("sent")).error);
  assert.deepEqual(answers.filter(Boolean), ["slow"]);
  a.say({ t: "send", who: b.player, id: "aaaaaaab1", text: "x".repeat(501) });
  assert.equal((await a.next("sent")).error, "unreadable");
  a.say({ t: "send", who: a.player, id: "aaaaaaab2", text: "me" });
  assert.equal((await a.next("no")).why, "who");
});
