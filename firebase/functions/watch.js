// The pure part of the watcher: what is on alert now, and what changed since last time. Tested in test/.

/** Region id → a short signature of its active alerts, like "AIR:Yellow" or "AIR:Red|ARTILLERY". */
function activeSignatures(list) {
  const out = {};
  for (const r of list) {
    const alerts = Array.isArray(r.activeAlerts) ? r.activeAlerts : [];
    if (alerts.length === 0 || !r.regionId) continue;
    const parts = alerts.map((a) => {
      const levels = (Array.isArray(a.activeAlertLevels) ? a.activeAlertLevels : [])
        .map((l) => l.alertLevel).filter(Boolean).sort();
      return levels.length ? `${a.type}:${levels.join("+")}` : String(a.type);
    });
    out[String(r.regionId)] = [...new Set(parts)].sort().join("|");
  }
  return out;
}

/** Region ids whose alerts started, ended or changed, with their new state ("" when over). */
function changes(prev, now) {
  const out = [];
  for (const id of new Set([...Object.keys(prev), ...Object.keys(now)])) {
    const before = prev[id] || "";
    const after = now[id] || "";
    if (before !== after) out.push({id, sig: after});
  }
  return out;
}

/**
 * Whether a fetched list looks broken rather than real. Some occupied areas are always on alert, so an empty list
 * while there were alerts a minute ago means the source failed, not that the war stopped.
 */
function suspicious(prev, now) {
  return Object.keys(now).length === 0 && Object.keys(prev).length > 0;
}

module.exports = {activeSignatures, changes, suspicious};
