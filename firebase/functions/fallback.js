// The alerts on now, straight from Ukraine Alarm, for the app when siren.pp.ua does not answer. It is always the whole
// list as Ukraine Alarm gives it, never put together from webhooks, so a lost webhook cannot leave it wrong.
// Pure but for the clock and the request passed in; index.js serves it. Tested in test/.

const EVERY = 60 * 1000; // Ukraine Alarm takes about one request a minute per key; a second one gets 429
const KEEP = 3 * 60 * 1000; // while Ukraine Alarm fails, the last list is given out until it is this old, then none

/** Only what the app reads, under the same names as in the API: names and empty fields are most of the text. */
function slim(list) {
  return list.map((r) => ({
    regionId: String(r.regionId),
    lastUpdate: r.lastUpdate,
    activeAlerts: (Array.isArray(r.activeAlerts) ? r.activeAlerts : []).map((a) => ({
      regionId: String(a.regionId),
      type: a.type,
      lastUpdate: a.lastUpdate,
      activeAlertLevels: (Array.isArray(a.activeAlertLevels) ? a.activeAlertLevels : [])
        .map((l) => ({alertLevel: l.alertLevel, createdAt: l.createdAt})),
    })),
  }));
}

/**
 * Answers for the app, asking Ukraine Alarm at most once per EVERY however many come. fetchList() gets its list,
 * clock() the time in ms, onError(e) hears why a request failed. An answer is {status, body, seconds}: the body has
 * the list and "at", when it was asked for, so the app can tell its age; seconds is how long a cache may keep it,
 * which is until the next request, so the caches in front add nothing to the age.
 */
function makeFallback(fetchList, clock = Date.now, onError = () => {}) {
  let last = null; // {at, alerts}
  let tried = -Infinity; // when Ukraine Alarm was last asked, also if it failed
  let asking = null; // the request under way, shared by everyone who comes meanwhile

  async function ask() {
    tried = clock();
    const at = tried;
    try {
      const list = await fetchList();
      // Some occupied areas are always on alert, so an empty list is a failed answer (see suspicious in watch.js).
      if (!Array.isArray(list) || list.length === 0) throw new Error("not a list, or an empty one");
      last = {at, alerts: slim(list)};
    } catch (e) {
      onError(e);
    }
  }

  return async function answer() {
    if (!asking && clock() - tried >= EVERY) asking = ask().finally(() => { asking = null; });
    if (asking) await asking;
    const now = clock();
    const seconds = Math.max(1, Math.floor((tried + EVERY - now) / 1000));
    if (!last || now - last.at > KEEP) return {status: 503, body: {error: "no current list"}, seconds};
    return {status: 200, body: last, seconds};
  };
}

module.exports = {makeFallback, slim, EVERY, KEEP};
