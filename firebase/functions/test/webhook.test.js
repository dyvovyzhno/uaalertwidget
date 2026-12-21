const test = require("node:test");
const assert = require("node:assert");
const crypto = require("node:crypto");
const {refusal, notes, pushFor, time, PUBLIC_KEY} = require("../webhook");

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

test("times: seven fractional digits, no zone (UTC) and none at all", () => {
  assert.strictEqual(time("2026-12-21T11:20:23.5210654Z"), Date.UTC(2026, 11, 21, 11, 20, 23, 521));
  assert.strictEqual(time("2026-12-21T11:20:23"), Date.UTC(2026, 11, 21, 11, 20, 23));
  assert.strictEqual(time("0001-01-01T00:00:00"), 0);
  assert.strictEqual(time(undefined), 0);
});

test("push: the region's levels for that type after the change, with their starts", () => {
  const p = pushFor(body);
  assert.strictEqual(p.topic, "r35");
  assert.deepStrictEqual(p.data, {
    r: "35", type: "AIR", on: "1", src: "hook", at: String(Date.UTC(2026, 10, 1, 20, 48, 19, 98)),
    lv: `Red:${Date.UTC(2026, 10, 1, 20, 48, 19)},Yellow:${Date.UTC(2026, 10, 1, 20, 40)}`,
  });
  for (const v of Object.values(p.data)) assert.strictEqual(typeof v, "string"); // FCM data takes strings only
});

test("push: an end, a level without a start, and bodies that are not one region's change", () => {
  assert.deepStrictEqual(pushFor({...body, status: "DEACTIVATE", activeAlertLevels: []}).data.lv, "");
  assert.strictEqual(pushFor({...body, status: "DEACTIVATE", activeAlertLevels: []}).data.on, "0");
  assert.strictEqual(pushFor({...body, activeAlertLevels: [{reason: ""}]}).data.lv, "-:0");
  assert.strictEqual(pushFor({...body, regionId: undefined}), null);
  assert.strictEqual(pushFor({...body, regionId: "35/x"}), null);
  assert.strictEqual(pushFor({...body, alarmType: ""}), null);
  assert.strictEqual(pushFor({...body, activeAlertLevels: undefined}), null);
});
