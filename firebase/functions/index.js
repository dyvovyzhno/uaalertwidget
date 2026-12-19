// Once a minute: read every active alert from siren.pp.ua, compare with the last minute, and push each change to
// FCM topic "r<regionId>". The app subscribes to its places' topics (with their districts and oblasts), refreshes
// on a push and decides itself what to tell the user. Deploy and logs: see README, "Push server".
const {onSchedule} = require("firebase-functions/v2/scheduler");
const {setGlobalOptions, logger} = require("firebase-functions/v2");
const {initializeApp} = require("firebase-admin/app");
const {getFirestore} = require("firebase-admin/firestore");
const {getMessaging} = require("firebase-admin/messaging");
const {activeSignatures, changes, suspicious} = require("./watch");

initializeApp();
setGlobalOptions({region: "europe-central2", maxInstances: 1});

const SOURCE = "https://siren.pp.ua/api/v3/alerts";
const STATE = "watch/active";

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
  },
);
