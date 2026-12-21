// Once a minute: read every active alert from siren.pp.ua, compare with the last minute, and push each change to
// FCM topic "r<regionId>". The app subscribes to its places' topics (with their districts and oblasts), refreshes
// on a push and decides itself what to tell the user. Then note in the catalog any kind of alert or field name not
// seen before. Deploy, logs and the catalog: see README, "Push server".
const {onSchedule} = require("firebase-functions/v2/scheduler");
const {setGlobalOptions, logger} = require("firebase-functions/v2");
const {initializeApp} = require("firebase-admin/app");
const {getFirestore} = require("firebase-admin/firestore");
const {getMessaging} = require("firebase-admin/messaging");
const {activeSignatures, changes, suspicious} = require("./watch");
const kinds = require("./kinds");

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
