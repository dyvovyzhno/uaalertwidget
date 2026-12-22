// Once a minute: read every active alert from siren.pp.ua, compare with the last minute, and push each change to
// FCM topic "r<regionId>". The app subscribes to its places' topics (with their districts and oblasts), refreshes
// on a push and decides itself what to tell the user. Then note in the catalog any kind of alert or field name not
// seen before. ukrainealarmWebhook below pushes Ukraine Alarm's webhooks at once, sooner than this check can, and
// alertsNow gives the app the current list when siren.pp.ua does not answer it.
// Deploy, logs and the catalog: see README, "Push server".
const {onSchedule} = require("firebase-functions/v2/scheduler");
const {onRequest} = require("firebase-functions/v2/https");
const {setGlobalOptions, logger} = require("firebase-functions/v2");
const {defineSecret} = require("firebase-functions/params");
const {initializeApp} = require("firebase-admin/app");
const {getFirestore, FieldValue} = require("firebase-admin/firestore");
const {getMessaging} = require("firebase-admin/messaging");
const {gzipSync} = require("node:zlib");
const {activeSignatures, changes, suspicious} = require("./watch");
const {makeFallback} = require("./fallback");
const kinds = require("./kinds");
const webhook = require("./webhook");

initializeApp();
setGlobalOptions({region: "europe-central2", maxInstances: 1});

const SOURCE = "https://siren.pp.ua/api/v3/alerts";
const STATE = "watch/active";
const CATALOG = {kinds: "alertKinds", fields: "alertFields"};

exports.watchAlerts = onSchedule(
  {schedule: "every 1 minutes", timeZone: "Europe/Kyiv", timeoutSeconds: 50, memory: "256MiB", retryCount: 0},
  async () => {
    const res = await fetch(SOURCE, {
      headers: {"Accept": "application/json", "User-Agent": "UAAlertsWidget-push/1.0"},
      signal: AbortSignal.timeout(20000),
    });
    if (!res.ok) throw new Error(`siren.pp.ua answered ${res.status}`);
    const list = await res.json();
    if (!Array.isArray(list)) throw new Error("siren.pp.ua: not a list");

    await pushChanges(list);
    try {
      await recordKinds(list);
    } catch (e) {
      catalog = null; // read it again next time, in case part of the writes went through
      logger.error("catalog: not updated", e);
    }
  },
);

async function pushChanges(list) {
  const now = activeSignatures(list);
  const ref = getFirestore().doc(STATE);
  const snap = await ref.get();
  if (!snap.exists) {
    // First run: remember, tell nobody.
    await ref.set({regions: now, at: Date.now()});
    logger.info(`baseline: ${Object.keys(now).length} regions on alert`);
    return;
  }
  const prev = snap.get("regions") || {};
  if (suspicious(prev, now)) {
    logger.warn("empty list while alerts were on: skipped");
    return;
  }
  const changed = changes(prev, now);
  if (changed.length === 0) return;

  const messaging = getMessaging();
  let failed = 0;
  for (let i = 0; i < changed.length; i += 100) {
    const batch = changed.slice(i, i + 100).map((c) => ({
      topic: `r${c.id}`,
      data: {r: c.id, on: c.sig ? "1" : "0", sig: c.sig},
      android: {priority: "high", ttl: 15 * 60 * 1000},
    }));
    const r = await messaging.sendEach(batch);
    failed += r.failureCount;
  }
  await ref.set({regions: now, at: Date.now()});
  logger.info(`pushed ${changed.length} changes (${failed} failed)`, {ids: changed.slice(0, 20).map((c) => c.id)});
}

// The catalog as stored and the places each kind had a minute ago, kept while the instance stays warm, so that a
// run reads nothing and writes only what changed. A cold start reads the two small collections once.
let catalog = null;
let lastPlaces = null;

async function recordKinds(list) {
  const seen = kinds.observe(list);
  if (seen.kinds.size === 0) return; // an empty list is a failed answer, not news (see suspicious)
  const db = getFirestore();
  if (!catalog) catalog = await loadCatalog(db);
  const {writes, news} = kinds.plan(catalog, seen, lastPlaces, Date.now());
  for (let i = 0; i < writes.length; i += 400) {
    const batch = db.batch();
    for (const w of writes.slice(i, i + 400)) batch.set(db.collection(CATALOG[w.section]).doc(w.id), w.data);
    await batch.commit();
  }
  for (const w of writes) catalog[w.section][w.id] = w.data;
  lastPlaces = kinds.placesOf(seen);
  for (const line of news) logger.warn(`catalog: ${line}`);
}

async function loadCatalog(db) {
  const out = {kinds: {}, fields: {}};
  for (const section of Object.keys(CATALOG)) {
    const snap = await db.collection(CATALOG[section]).get();
    for (const d of snap.docs) out[section][d.id] = toDates(d.data());
  }
  return out;
}

/** Firestore gives Timestamps back; the catalog works with Dates. */
function toDates(v) {
  if (v && typeof v.toDate === "function") return v.toDate();
  if (v && typeof v === "object" && !Array.isArray(v)) {
    return Object.fromEntries(Object.entries(v).map(([k, x]) => [k, toDates(x)]));
  }
  return v;
}

// Webhooks from Ukraine Alarm, the source siren.pp.ua mirrors. They come a few seconds after an alert changes, sooner
// than the mirror and the minute check show it, so each one is pushed at once with the region's new state for that
// alert type (the app shows it until the mirror agrees); the minute check above stays as the fallback. Each also
// goes into the catalog, in its own collections. Subscribing the key to this URL: see README, "Ukraine Alarm webhooks".
const HOOK = {kinds: "webhookKinds", fields: "webhookFields"};
let hookFields = null; // field id → example as stored, once read after a cold start
const hookKinds = new Set(); // kind ids known to be stored

exports.ukrainealarmWebhook = onRequest({timeoutSeconds: 30, memory: "256MiB", maxInstances: 5}, async (req, res) => {
  if (req.method !== "POST") {
    res.status(405).send("POST only");
    return;
  }
  const why = webhook.refusal((name) => req.get(name), req.rawBody, Math.floor(Date.now() / 1000));
  if (why) {
    logger.warn(`webhook refused: ${why}`);
    res.status(401).send("refused");
    return;
  }
  let body;
  try {
    body = JSON.parse(req.rawBody.toString("utf8"));
  } catch (e) {
    body = null;
  }
  if (!body || typeof body !== "object" || Array.isArray(body)) {
    logger.warn("webhook: body is not a JSON object", {raw: req.rawBody.toString("utf8").slice(0, 500)});
    res.status(400).send("not a JSON object");
    return;
  }
  logger.info("webhook", {body});
  const push = webhook.pushFor(body);
  if (push) {
    try {
      await getMessaging().send({topic: push.topic, data: push.data, android: {priority: "high", ttl: 15 * 60 * 1000}});
      logger.info(`webhook pushed ${push.topic}`, push.data);
    } catch (e) {
      logger.error(`webhook push to ${push.topic} failed`, e);
    }
  }
  try {
    await recordHook(body);
  } catch (e) {
    hookFields = null;
    logger.error("catalog: webhook not recorded", e);
  }
  res.status(200).send("ok");
});

async function recordHook(body) {
  const db = getFirestore();
  const n = webhook.notes(body);
  const at = new Date();
  const news = [];
  const example = {regionId: n.place, status: n.status, at};
  for (const [id, k] of n.kinds) {
    const ref = db.collection(HOOK.kinds).doc(id);
    if (!hookKinds.has(id)) {
      const created = await createOnce(ref, {
        type: k.type, level: k.level, reason: k.reason, firstSeen: at, lastSeen: at,
        events: 1, activations: k.activation ? 1 : 0, example, lastExample: example, sample: n.sample,
      });
      hookKinds.add(id);
      if (created) {
        news.push(`new webhook kind "${id}" in region ${n.place}: ${n.sample}`);
        continue;
      }
    }
    await ref.update({
      lastSeen: at, lastExample: example,
      events: FieldValue.increment(1), activations: FieldValue.increment(k.activation ? 1 : 0),
    });
  }
  if (!hookFields) {
    const snap = await db.collection(HOOK.fields).get();
    hookFields = Object.fromEntries(snap.docs.map((d) => [d.id, d.get("example") || ""]));
  }
  for (const [path, ex] of n.fields) {
    const id = webhook.docId(path);
    const ref = db.collection(HOOK.fields).doc(id);
    if (!(id in hookFields)) {
      if (await createOnce(ref, {path, firstSeen: at, example: ex})) news.push(`new webhook field ${path}: ${ex || "(empty)"}`);
      hookFields[id] = ex;
    } else if (!hookFields[id] && ex) {
      await ref.set({example: ex, firstValueAt: at}, {merge: true});
      hookFields[id] = ex;
      news.push(`first value of webhook field ${path}: ${ex}`);
    }
  }
  for (const line of news) logger.warn(`catalog: ${line}`);
}

/** Creates the document unless it exists (another instance may have just made it); true if this call made it. */
async function createOnce(ref, data) {
  try {
    await ref.create(data);
    return true;
  } catch (e) {
    if (e.code === 6) return false; // ALREADY_EXISTS
    throw e;
  }
}

// The current alerts straight from Ukraine Alarm, for the app when siren.pp.ua does not answer (fallback.js). Phones
// ask at https://uaalertwidget.web.app/alerts.json: Firebase Hosting passes the request here (firebase.json) and keeps
// the answer for the rest of the minute, so this runs about once a minute per Hosting location during an outage of
// the mirror, and hardly ever otherwise. The key stays here; the app has none.
const UKRAINEALARM_KEY = defineSecret("UKRAINEALARM_KEY");

const fallback = makeFallback(async () => {
  const res = await fetch("https://api.ukrainealarm.com/api/v3/alerts", {
    headers: {"Accept": "application/json", "Authorization": UKRAINEALARM_KEY.value().trim()},
    signal: AbortSignal.timeout(6000), // the app itself waits 5 to 8 s
  });
  if (!res.ok) throw new Error(`Ukraine Alarm answered ${res.status}`);
  return res.json();
}, Date.now, (e) => logger.warn(`fallback: ${e.message}`));

exports.alertsNow = onRequest(
  {secrets: [UKRAINEALARM_KEY], timeoutSeconds: 15, memory: "256MiB", maxInstances: 1},
  async (req, res) => {
    if (req.method !== "GET" && req.method !== "HEAD") {
      res.status(405).send("GET only");
      return;
    }
    const a = await fallback();
    res.status(a.status).set({
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": `public, max-age=0, s-maxage=${a.seconds}`,
      "Vary": "Accept-Encoding",
    });
    const text = JSON.stringify(a.body);
    if (/\bgzip\b/.test(req.get("accept-encoding") || "")) res.set("Content-Encoding", "gzip").end(gzipSync(text));
    else res.end(text);
  },
);
