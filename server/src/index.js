/**
 * Keeps what Clover players' items and names look like, so other Clover players can see them.
 *
 *   POST /me      your looks, signed with the key Mojang gives your game
 *   POST /looks   the looks of the players around you, by account id
 *
 * The only things kept are an account id, the looks, and when they last changed. Messages between
 * players are in chat.js.
 */
import { chat, Inbox } from "./chat.js";
import { Group } from "./groups.js";

export { Group, Inbox };

const MAX_LOOKS = 32 * 1024;
const MAX_UPLOAD = 64 * 1024;
const MAX_PLAYERS = 100;
const MAX_CLOCK_MS = 10 * 60_000;
const KEYS_URL = "https://api.minecraftservices.com/publickeys";
const KEYS_MS = 24 * 3600_000;

/**
 * The keys Mojang signs players' keys with, as listed at KEYS_URL in December 2026. Mojang turns
 * away requests from Cloudflare, so these are what the server normally checks with. If Mojang
 * changes its keys, uploads start failing with "Mojang did not sign that key." and these need updating.
 */
const BUILT_IN_KEYS = [
  "MIICIjANBgkqhkiG9w0BAQEFAAOCAg8AMIICCgKCAgEAylB4B6m5lz7jwrcFz6Fd/fnfUhcvlxsTSn5kIK/2aGG1C3kMy4VjhwlxF6BFUSnfxhNswPjh3ZitkBxEAFY25uzkJFRwHwVA9mdwjashXILtR6OqdLXXFVyUPIURLOSWqGNBtb08EN5fMnG8iFLgEJIBMxs9BvF3s3/FhuHyPKiVTZmXY0WY4ZyYqvoKR+XjaTRPPvBsDa4WI2u1zxXMeHlodT3lnCzVvyOYBLXL6CJgByuOxccJ8hnXfF9yY4F0aeL080Jz/3+EBNG8RO4ByhtBf4Ny8NQ6stWsjfeUIvH7bU/4zCYcYOq4WrInXHqS8qruDmIl7P5XXGcabuzQstPf/h2CRAUpP/PlHXcMlvewjmGU6MfDK+lifScNYwjPxRo4nKTGFZf/0aqHCh/EAsQyLKrOIYRE0lDG3bzBh8ogIMLAugsAfBb6M3mqCqKaTMAf/VAjh5FFJnjS+7bE+bZEV0qwax1CEoPPJL1fIQjOS8zj086gjpGRCtSy9+bTPTfTR/SJ+VUB5G2IeCItkNHpJX2ygojFZ9n5Fnj7R9ZnOM+L8nyIjPu3aePvtcrXlyLhH/hvOfIOjPxOlqW+O5QwSFP4OEcyLAUgDdUgyW36Z5mB285uKW/ighzZsOTevVUG2QwDItObIV6i8RCxFbN2oDHyPaO5j1tTaBNyVt8CAwEAAQ==",
  "MIICIjANBgkqhkiG9w0BAQEFAAOCAg8AMIICCgKCAgEAt4t9NPuu7cktclnaH7eZj0omkLcJHeLz5MKsyJEntHZ0INtuBjSSul3Pp3pBeJN8k3ADdcdBLUN90bcAi7WsQqTx3Ft363q3W7TbM8j2iTEdp/0uVspoRt/DP1tkaWFs/w2WwUv9jbVoBUzfUc4pSTIxRwdjmqjZQfvjwKNDbOx3IhP2H0WXodbISejPi1wBZqNW4m1rnZAXp/EpUguxA8mobCa4vUCBkyFDyXdl69/wUSJHyCPmgcMJ364OlAhIqtwVPShBZObvrK/f0BYk6ShJD3N7TFDatSYsIIdcTKRknaIm91s+EsMrdB9U4Yw+ZJ/pyCB4S3vk8zfDCnb0DWIxYH3/EMzaxl77djmTmMzi/JDITup5z3jfWtRZmrAhU2/+W5IO5hEpo3/bCS9PXIY5xb41Lmp2ZO8dXKtyD66Chchy0W129n8vPl2GIruOdrxsjZAHnneyAb9jm0uaGaphwnEnuecX/qgHY6ZMtayvLLsPst8PO6R1vufMy8WqjK+j7LnC1krL7CPDg0NEhyQTmw5l+NCNjSlvB1juM9V4PARg0bYCOkGXm7ydRCjSSH8CJXZpwnd5cBB5WKAX3KPzutRgMi/LFwNSMZzFuUyXaYOZPpD259yqph1LmGqegEdDriACVU+dVEONFMm8eIuBofe7ljmsAFKW9BINwK0CAwEAAQ==",
];

export const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;

/** Something wrong with what was sent, told to the sender. */
export class Refused extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

export default {
  async fetch(request, env) {
    try {
      const { pathname } = new URL(request.url);
      if (request.method === "GET" && pathname === "/") return new Response("Clover's sharing server is running.\n");
      if (pathname.startsWith("/chat/")) return await chat(request, env, pathname);
      if (request.method !== "POST") throw new Refused(404, "Nothing here.");
      if (pathname === "/me") return Response.json(await store(request, env));
      if (pathname === "/looks") return Response.json(await look(request, env));
      throw new Refused(404, "Nothing here.");
    } catch (error) {
      if (error instanceof Refused) return Response.json({ error: error.message }, { status: error.status });
      console.error(error);
      return Response.json({ error: "Something went wrong." }, { status: 500 });
    }
  },
};

// ── the table ────────────────────────────────────────────────────────────────

let ready;

/** Made on first use, so setting the server up is one button and nothing to run afterwards. */
function database(env) {
  ready ??= env.DB.prepare(
    "CREATE TABLE IF NOT EXISTS looks (player TEXT PRIMARY KEY, version INTEGER NOT NULL, looks TEXT NOT NULL)",
  ).run().catch((error) => {
    ready = undefined;
    throw error;
  });
  return ready.then(() => env.DB);
}

// ── reading ──────────────────────────────────────────────────────────────────

/**
 * Asked with the version of each player's looks the game already has, and answered with only the
 * ones that differ. Looks that were taken down stay as an empty entry so that games holding the old
 * ones hear about it.
 */
async function look(request, env) {
  const { players } = await body(request);
  if (!players || typeof players !== "object" || Array.isArray(players)) throw new Refused(400, "No players.");
  const ids = Object.keys(players);
  if (ids.length > MAX_PLAYERS) throw new Refused(400, "Too many players.");
  if (!ids.every((id) => UUID.test(id))) throw new Refused(400, "That is not an account id.");
  if (!ids.length) return { players: {} };
  const db = await database(env);
  const { results } = await db.prepare(
    `SELECT player, version, looks FROM looks WHERE player IN (${ids.map(() => "?").join(",")})`,
  ).bind(...ids).all();
  const out = {};
  for (const row of results) {
    const has = Number(players[row.player]) || 0;
    if (row.version === has || (!has && row.looks === "{}")) continue;
    out[row.player] = { version: row.version, looks: JSON.parse(row.looks) };
  }
  return { players: out };
}

// ── writing ──────────────────────────────────────────────────────────────────

async function store(request, env) {
  const sent = await body(request);
  const { player, time, looks } = sent;
  if (typeof looks !== "string" || looks.length > MAX_LOOKS) throw new Refused(413, "Those looks are too big.");
  await signedBy(sent, "clover-looks", looks, env);

  let parsed;
  try {
    parsed = JSON.parse(looks);
  } catch {
    throw new Refused(400, "Those looks can't be read.");
  }
  if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) throw new Refused(400, "Those looks can't be read.");

  const db = await database(env);
  // The time was signed, so an old upload caught and sent again can't undo a newer one.
  await db.prepare(
    "INSERT INTO looks (player, version, looks) VALUES (?1, ?2, ?3) " +
      "ON CONFLICT (player) DO UPDATE SET version = ?2, looks = ?3 WHERE version < ?2",
  ).bind(player, time, JSON.stringify(parsed)).run();
  return { version: time };
}

/**
 * Mojang signs each player's key together with their account id. So a good signature on the key says
 * who holds it, and a good signature on the rest says that they sent it. What it is for is part of what
 * is signed, so a signature made for one thing is no good for another.
 */
export async function signedBy({ player, time, signature, key, keyExpires, keySignature }, purpose, what, env) {
  if (typeof player !== "string" || !UUID.test(player)) throw new Refused(400, "That is not an account id.");
  if (!Number.isSafeInteger(time) || Math.abs(Date.now() - time) > MAX_CLOCK_MS)
    throw new Refused(400, "The computer's clock is wrong.");
  if (!Number.isSafeInteger(keyExpires) || keyExpires < Date.now()) throw new Refused(401, "That key has expired.");
  const keyBytes = bytes(key);
  const signedKey = new Uint8Array(24 + keyBytes.length);
  signedKey.set(Uint8Array.from(player.replaceAll("-", "").match(/../g), (hex) => parseInt(hex, 16)));
  new DataView(signedKey.buffer).setBigInt64(16, BigInt(keyExpires));
  signedKey.set(keyBytes, 24);
  if (!(await signedByMojang(signedKey, bytes(keySignature), env))) throw new Refused(401, "Mojang did not sign that key.");

  const text = new TextEncoder().encode(`${purpose}\n${player}\n${time}\n${what}`);
  if (!(await check(keyBytes, "SHA-256", bytes(signature), text))) throw new Refused(401, "The signature is wrong.");
}

async function signedByMojang(data, signature, env) {
  for (const key of await mojangKeys(env)) if (await check(bytes(key), "SHA-1", signature, data)) return true;
  return false;
}

async function check(key, hash, signature, data) {
  try {
    const algorithm = { name: "RSASSA-PKCS1-v1_5", hash };
    return await crypto.subtle.verify(algorithm, await crypto.subtle.importKey("spki", key, algorithm, false, ["verify"]), signature, data);
  } catch {
    return false;
  }
}

let keys, keysAt = 0;

async function mojangKeys(env) {
  if (env.TEST_KEY) return [env.TEST_KEY];
  if (keys && Date.now() - keysAt < KEYS_MS) return keys;
  try {
    const answer = await fetch(KEYS_URL, { signal: AbortSignal.timeout(5000) });
    if (!answer.ok) throw new Error(`Mojang answered ${answer.status}`);
    const list = (await answer.json()).playerCertificateKeys.map((k) => k.publicKey);
    if (!list.length) throw new Error("Mojang sent no keys");
    keys = list;
    keysAt = Date.now();
  } catch (error) {
    console.warn("Using the built-in keys:", error.message);
    keys ??= BUILT_IN_KEYS;
    // Asked again in five minutes rather than on every upload.
    keysAt = Date.now() - KEYS_MS + 5 * 60_000;
  }
  return keys;
}

// ── helpers ──────────────────────────────────────────────────────────────────

/** The request's JSON, cut off as soon as it is longer than anything Clover sends. */
export async function body(request) {
  const sent = await raw(request, MAX_UPLOAD);
  try {
    const parsed = JSON.parse(new TextDecoder().decode(sent));
    if (parsed && typeof parsed === "object") return parsed;
  } catch {
    // Answered below.
  }
  throw new Refused(400, "That can't be read.");
}

function bytes(base64) {
  try {
    return Uint8Array.from(atob(base64), (c) => c.charCodeAt(0));
  } catch {
    throw new Refused(400, "That can't be read.");
  }
}

export async function raw(request, most) {
  const chunks = [];
  let size = 0;
  for await (const chunk of request.body ?? []) {
    size += chunk.length;
    if (size > most) throw new Refused(413, "That is too big.");
    chunks.push(chunk);
  }
  return new Uint8Array(await new Blob(chunks).arrayBuffer());
}
