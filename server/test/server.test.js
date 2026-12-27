import assert from "node:assert/strict";
import { generateKeyPairSync, sign } from "node:crypto";
import { after, before, test } from "node:test";
import { fileURLToPath } from "node:url";
import { unstable_startWorker as startWorker } from "wrangler";

const mojang = generateKeyPairSync("rsa", { modulusLength: 2048 });
const spki = (pair) => pair.publicKey.export({ type: "spki", format: "der" });
const ANNA = "11111111-2222-4333-8444-555555555555", BEN = "aaaaaaaa-bbbb-4ccc-9ddd-eeeeeeeeeeee";

let worker;
before(async () => {
  worker = await startWorker({
    config: fileURLToPath(new URL("../wrangler.jsonc", import.meta.url)),
    bindings: { TEST_KEY: { type: "plain_text", value: spki(mojang).toString("base64") } },
    dev: { persist: false, server: { port: 0 }, inspector: false, logLevel: "error" },
  });
  await worker.ready;
});
after(() => worker.dispose());

async function post(path, body) {
  const answer = await worker.fetch(`http://clover${path}`, { method: "POST", body: typeof body === "string" ? body : JSON.stringify(body) });
  return { status: answer.status, body: await answer.json() };
}

function upload(player, looks, { pair = generateKeyPairSync("rsa", { modulusLength: 2048 }), signer = mojang, time = Date.now(), expires = Date.now() + 3600_000, claim = player } = {}) {
  const key = spki(pair), head = Buffer.alloc(24);
  Buffer.from(player.replaceAll("-", ""), "hex").copy(head);
  head.writeBigInt64BE(BigInt(expires), 16);
  const text = typeof looks === "string" ? looks : JSON.stringify(looks);
  return {
    player: claim, time, looks: text,
    signature: sign("sha256", Buffer.from(`clover-looks\n${claim}\n${time}\n${text}`), pair.privateKey).toString("base64"),
    key: key.toString("base64"), keyExpires: expires,
    keySignature: sign("sha1", Buffer.concat([head, key]), signer.privateKey).toString("base64"),
  };
}

test("looks come back to anyone who asks, once per version", async () => {
  const looks = { items: [{ id: "HYPERION", dye: 255 }] };
  const sent = await post("/me", upload(ANNA, looks));
  assert.equal(sent.status, 200);
  const first = await post("/looks", { players: { [ANNA]: 0, [BEN]: 0 } });
  assert.deepEqual(first.body, { players: { [ANNA]: { version: sent.body.version, looks } } });
  assert.deepEqual((await post("/looks", { players: { [ANNA]: sent.body.version } })).body, { players: {} });
});

test("turning sharing off reaches games that already have the looks", async () => {
  const sent = await post("/me", upload(ANNA, { items: [] }, { time: Date.now() + 10 }));
  await post("/me", upload(ANNA, {}, { time: Date.now() + 20 }));
  assert.deepEqual((await post("/looks", { players: { [ANNA]: sent.body.version } })).body.players[ANNA].looks, {});
  assert.deepEqual((await post("/looks", { players: { [ANNA]: 0 } })).body, { players: {} });
});

test("an older upload never replaces a newer one", async () => {
  const now = Date.now() + 1000;
  await post("/me", upload(BEN, { a: 1 }, { time: now }));
  await post("/me", upload(BEN, { a: 2 }, { time: now - 500 }));
  assert.deepEqual((await post("/looks", { players: { [BEN]: 0 } })).body.players[BEN].looks, { a: 1 });
});

test("nobody can change another player's looks", async () => {
  const stranger = generateKeyPairSync("rsa", { modulusLength: 2048 });
  assert.equal((await post("/me", upload(ANNA, {}, { claim: BEN }))).status, 401, "a key for one account used for another");
  assert.equal((await post("/me", upload(ANNA, {}, { signer: stranger }))).status, 401, "a key Mojang did not sign");
  assert.equal((await post("/me", upload(ANNA, {}, { expires: Date.now() - 1 }))).status, 401, "an expired key");
  assert.equal((await post("/me", { ...upload(ANNA, {}), looks: '{"a":3}' })).status, 401, "looks changed after signing");
  assert.equal((await post("/me", upload(ANNA, {}, { time: Date.now() - 3600_000 }))).status, 400, "an hour-old upload");
});

test("anything malformed or too big is refused", async () => {
  assert.equal((await post("/me", upload(ANNA, "x".repeat(33 * 1024)))).status, 413);
  assert.equal((await post("/me", "x".repeat(70 * 1024))).status, 413);
  assert.equal((await post("/me", upload(ANNA, "[]"))).status, 400);
  assert.equal((await post("/me", "nonsense")).status, 400);
  assert.equal((await post("/looks", { players: { "' OR 1=1": 0 } })).status, 400);
  assert.equal((await post("/looks", {})).status, 400);
  assert.equal((await post("/nothing", {})).status, 404);
});
