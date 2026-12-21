const test = require("node:test");
const assert = require("node:assert");
const crypto = require("node:crypto");
const {refusal, notes, PUBLIC_KEY} = require("../webhook");

const {publicKey, privateKey} = crypto.generateKeyPairSync("rsa", {modulusLength: 2048});
const NOW = 1797000000;

/** A request as Ukraine Alarm would send it, signed with the test key. */
function request(body, {ts = NOW, key = privateKey, alg = "rsa-sha256"} = {}) {
  const raw = Buffer.from(JSON.stringify(body));
  const signature = crypto.sign("sha256", Buffer.concat([Buffer.from(`${ts}.`), raw]), key).toString("base64");
  const headers = {"x-webhook-signature": signature, "x-webhook-timestamp": String(ts), "x-webhook-signature-alg": alg};
  return {header: (name) => headers[name.toLowerCase()], raw, headers};
}

const body = {
  status: "Activate", regionId: 35, alarmType: "AIR", createdAt: "2026-11-01T20:48:19.0983988Z",
  alertLevel: "Red", reason: "Missile threat",
  activeAlertLevels: [
    {alertLevel: "Red", reason: "Missile threat", createdAt: "2026-11-01T20:48:19Z"},
    {alertLevel: "Yellow", reason: "UAV activity", createdAt: "2026-11-01T20:40:00Z"},
  ],
};

test("a signed, fresh request is accepted", () => {
  const r = request(body);
  assert.strictEqual(refusal(r.header, r.raw, NOW + 10, publicKey), "");
});

test("anything else is refused, with the reason", () => {
  const r = request(body);
  assert.strictEqual(refusal(r.header, Buffer.from(r.raw.toString().replace("Red", "Yellow")), NOW, publicKey),
    "signature does not match");
  assert.strictEqual(refusal(r.header, r.raw, NOW + 301, publicKey), "timestamp too old or in the future");
  assert.strictEqual(refusal(() => undefined, r.raw, NOW, publicKey), "no signature");
  const other = request(body, {key: crypto.generateKeyPairSync("rsa", {modulusLength: 2048}).privateKey});
  assert.strictEqual(refusal(other.header, other.raw, NOW, publicKey), "signature does not match");
  const alg = request(body, {alg: "hmac-sha256"});
  assert.strictEqual(refusal(alg.header, alg.raw, NOW, publicKey), "algorithm hmac-sha256");
  assert.strictEqual(refusal(r.header, undefined, NOW, publicKey), "no body");
  // The real key is a valid RSA key: a request signed by someone else fails on the signature, not on the key.
  assert.strictEqual(refusal(r.header, r.raw, NOW, PUBLIC_KEY), "signature does not match");
});

test("notes: the change and every level still on, each a kind; only the change counts as an activation", () => {
  const n = notes(body);
  assert.deepStrictEqual([...n.kinds.keys()], ["AIR · Red · Missile threat", "AIR · Yellow · UAV activity"]);
  assert.strictEqual(n.kinds.get("AIR · Red · Missile threat").activation, true);
  assert.strictEqual(n.kinds.get("AIR · Yellow · UAV activity").activation, false);
  assert.strictEqual(n.place, "35");
  assert.strictEqual(n.fields.get("activeAlertLevels[].reason"), "Missile threat");
  assert.strictEqual(n.fields.get("alarmType"), "AIR");
});

test("notes: an end with nothing left on, and a body with no level", () => {
  const end = notes({status: "DEACTIVATE", regionId: 14, alarmType: "AIR", alertLevel: "Red", reason: "", activeAlertLevels: []});
  assert.deepStrictEqual([...end.kinds.keys()], ["AIR · Red"]);
  assert.strictEqual(end.kinds.get("AIR · Red").activation, false);
  assert.strictEqual(end.fields.get("activeAlertLevels"), "");
  const bare = notes({status: "Activate", regionId: 1, alarmType: "ARTILLERY"});
  assert.deepStrictEqual([...bare.kinds.keys()], ["ARTILLERY · -"]);
  assert.strictEqual(bare.kinds.get("ARTILLERY · -").activation, true);
});
