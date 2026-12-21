// Webhooks from Ukraine Alarm (api.ukrainealarm.com): checking that a request really comes from them, and what it
// adds to the catalog. Pure; index.js receives the request and writes Firestore. Tested in test/.
//
// A webhook body looks like {"status": "Activate", "regionId": 35, "alarmType": "AIR", "alertLevel": "Red",
// "reason": "...", "createdAt": "...", "activeAlertLevels": [{"alertLevel": "Red", "reason": "...", "createdAt": "..."}]}:
// status, alertLevel and reason describe this one change, activeAlertLevels the region's whole state after it.
const crypto = require("node:crypto");
const {kindId, docId} = require("./kinds");

// Ukraine Alarm's key for webhook signatures, published at https://api.ukrainealarm.com/webhook-public.pem. That
// page is behind a Cloudflare check that scripts cannot pass; this copy is the one three other projects on GitHub
// carry, identical in all three. If it ever changes, every webhook is refused and the log says "signature".
const PUBLIC_KEY = `-----BEGIN PUBLIC KEY-----
MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAweyCrYtdAlrOrw4/v7y7
4u8h/dXuxZrcg3MvFw2wMvWpY3cnx6JQBapFG7zbWDwKEa5rBYxciynFTJpc9Hjn
ifOEJ1DRlgFsJG8ANXFC1JCJijbvMHa8QuoVbm25S9Z27YYYgjVxtG8baJ7Uilnc
dYGjHm+I7hyS069wrr8dhKh5WuvbRQ09vIU1NMkFafpla10la6TrlgZpJNcsOZfh
JD6cpK1bnzSSoRzOgPvdZhvh+Wndxk2IyulYhdKh0/mAU7EzC54T0BB/gSbWIoLR
LA20/WF4xWz70gn2j5ywWSNMkf3BPIkeVIcw/36zCmx7CdoW6iAl3d4WBbHlNQXc
SQIDAQAB
-----END PUBLIC KEY-----`;

const MAX_SKEW = 5 * 60; // seconds; older requests are refused, so a copied one cannot be sent again later
const MAX_TEXT = 300;

/**
 * Why a request is not a genuine webhook, or "" when it is. The signature is RSA-SHA256 (PKCS#1 v1.5) over
 * "<X-Webhook-Timestamp>.<raw body>", in base64 in X-Webhook-Signature. header(name) reads a request header.
 */
function refusal(header, rawBody, nowSeconds, key = PUBLIC_KEY) {
  const signature = header("x-webhook-signature");
  const timestamp = header("x-webhook-timestamp");
  const alg = String(header("x-webhook-signature-alg") || "").toLowerCase();
  if (!signature || !timestamp) return "no signature";
  if (alg && alg !== "rsa-sha256") return `algorithm ${alg}`;
  if (!/^\d+$/.test(timestamp)) return "bad timestamp";
  if (Math.abs(nowSeconds - Number(timestamp)) > MAX_SKEW) return "timestamp too old or in the future";
  if (!Buffer.isBuffer(rawBody)) return "no body";
  let ok = false;
  try {
    ok = crypto.verify("sha256", Buffer.concat([Buffer.from(`${timestamp}.`), rawBody]), key,
      Buffer.from(signature, "base64"));
  } catch (e) {
    return `signature: ${e.message}`;
  }
  return ok ? "" : "signature does not match";
}

const text = (v) => {
  const s = typeof v === "string" ? v : JSON.stringify(v);
  return s.length > MAX_TEXT ? s.slice(0, MAX_TEXT) + "…" : s;
};
const isEmpty = (v) => v === null || v === undefined || v === "" || (typeof v === "object" && Object.keys(v).length === 0);

/**
 * What one webhook adds to the catalog: the kinds it names (its own change and every level still on), with
 * whether this event switched that kind on, and every field path with an example value.
 */
function notes(body) {
  const type = String(body.alarmType || body.type || "");
  const kinds = new Map();
  const add = (level, reason, activation) => {
    const r = String(reason || "").trim();
    const id = kindId(type, String(level || ""), r);
    const k = kinds.get(id) || {type, level: String(level || ""), reason: r, activation: false};
    k.activation = k.activation || activation;
    kinds.set(id, k);
  };
  add(body.alertLevel, body.reason, /^activate$/i.test(String(body.status || "")));
  for (const l of Array.isArray(body.activeAlertLevels) ? body.activeAlertLevels : []) {
    if (l && typeof l === "object") add(l.alertLevel, l.reason, false);
  }
  const fields = new Map();
  const walk = (v, path) => {
    if (v && typeof v === "object" && !isEmpty(v)) {
      if (Array.isArray(v)) for (const x of v) walk(x, path + "[]");
      else for (const [key, x] of Object.entries(v)) walk(x, path ? `${path}.${key}` : key);
    } else if (path) {
      const ex = isEmpty(v) ? "" : text(v);
      if (!fields.has(path) || (fields.get(path) === "" && ex !== "")) fields.set(path, ex);
    }
  };
  walk(body, "");
  return {kinds, fields, place: String(body.regionId || ""), status: String(body.status || ""), sample: text(body)};
}

/** A UTC time from the API as milliseconds; the zone is sometimes left out, "0001-..." means none. 0 if missing. */
function time(t) {
  if (typeof t !== "string" || t === "" || t.startsWith("0001")) return 0;
  const ms = Date.parse(/(Z|[+-]\d\d:\d\d)$/.test(t) ? t : t + "Z");
  return Number.isFinite(ms) && ms > 0 ? ms : 0;
}

/**
 * The push one webhook makes, or null when the body is not a change of one region's alert of one type. It goes to
 * the region's topic, like the minute check's, and carries the region's state for that type after the change:
 * lv lists the levels on, as "Red:<start ms>,Yellow:<start ms>" (a level without one is "-"), empty when that type is
 * over. The app overlays it on the list until siren.pp.ua shows the same, which takes it a little longer.
 */
function pushFor(body) {
  const r = String(body.regionId ?? "");
  const type = String(body.alarmType || "");
  if (!/^\d+$/.test(r) || !/^[A-Z_]+$/.test(type) || !Array.isArray(body.activeAlertLevels)) return null;
  const levels = new Map();
  for (const l of body.activeAlertLevels) {
    const level = l && typeof l.alertLevel === "string" && /^[A-Za-z]+$/.test(l.alertLevel) ? l.alertLevel : "-";
    const start = time(l && l.createdAt);
    if (!levels.has(level) || (start && (!levels.get(level) || start < levels.get(level)))) levels.set(level, start);
  }
  const lv = [...levels].sort(([a], [b]) => a.localeCompare(b)).map(([level, start]) => `${level}:${start}`).join(",");
  return {
    topic: `r${r}`,
    data: {r, type, lv, on: lv ? "1" : "0", at: String(time(body.createdAt) || Date.now()), src: "hook"},
  };
}

module.exports = {refusal, notes, pushFor, time, docId, PUBLIC_KEY, MAX_SKEW};
