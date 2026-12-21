// A catalog of every kind of alert the source has sent (alert type + level + reason), with when each was first and
// last seen, how often it started and where. Also every field name in the source's answer, so that a new field (a
// list of threats, say) shows up as well. This is the pure part; index.js keeps it in Firestore. Tested in test/.

const KIND_HEARTBEAT = 10 * 60 * 1000; // lastSeen of a kind that is on stays at most this old
const FIELD_HEARTBEAT = 6 * 60 * 60 * 1000;
const MAX_FIELDS = 300; // more than this and the source is sending keys that are data; stop adding them
const MAX_TEXT = 300;

/** A Firestore document id for any text: no slashes, not too long, not one of the reserved forms. */
function docId(text) {
  const id = String(text).replace(/\//g, "∕").slice(0, 300);
  return id === "" || id === "." || id === ".." || /^__.*__$/.test(id) ? `_${id}_` : id;
}

/** "AIR · Yellow", "ARTILLERY · Red", "AIR · Red · <reason>": the catalog's id of one kind. */
function kindId(type, level, reason) {
  return docId([type || "?", level || "-", ...(reason ? [reason] : [])].join(" · "));
}

/** A value as short text for the catalog. */
function text(v) {
  const s = typeof v === "string" ? v : JSON.stringify(v);
  return s.length > MAX_TEXT ? s.slice(0, MAX_TEXT) + "…" : s;
}

const isEmpty = (v) => v === null || v === undefined || v === "" || (typeof v === "object" && Object.keys(v).length === 0);

/**
 * What the list shows now: each kind with the places that have it (by the alert's own region, so an oblast alert
 * repeated under its communities counts once), and every field path, like "activeAlerts[].type", with an example.
 */
function observe(list) {
  const regions = Array.isArray(list) ? list.filter((r) => r && typeof r === "object") : [];
  const names = {};
  for (const r of regions) {
    if (r.regionId) names[String(r.regionId)] = {regionName: r.regionName || "", regionType: r.regionType || ""};
  }
  const kinds = new Map();
  for (const r of regions) {
    for (const a of Array.isArray(r.activeAlerts) ? r.activeAlerts : []) {
      if (!a || typeof a !== "object") continue;
      const place = String(a.regionId || r.regionId || "");
      const levels = Array.isArray(a.activeAlertLevels) && a.activeAlertLevels.length ? a.activeAlertLevels : [{}];
      for (const l of levels) {
        const type = String(a.type || "");
        const level = String((l && l.alertLevel) || "");
        const reason = String((l && l.reason) || "").trim();
        const id = kindId(type, level, reason);
        let k = kinds.get(id);
        if (!k) {
          k = {type, level, reason, places: new Set(), sample: text(a), example: where(names, place, a.regionType)};
          kinds.set(id, k);
        }
        if (place) k.places.add(place);
      }
    }
  }
  const fields = new Map();
  const note = (path, v) => {
    if (!path) return;
    const ex = isEmpty(v) ? "" : text(v);
    if (!fields.has(path) || (fields.get(path) === "" && ex !== "")) fields.set(path, ex);
  };
  const walk = (v, path) => {
    if (v && typeof v === "object" && !isEmpty(v)) {
      if (Array.isArray(v)) for (const x of v) walk(x, path + "[]");
      else for (const [key, x] of Object.entries(v)) walk(x, path ? `${path}.${key}` : key);
    } else {
      note(path, v);
    }
  };
  for (const r of regions) walk(r, "");
  return {kinds, fields, names};
}

function where(names, id, type) {
  const n = names[id] || {};
  return {regionId: id, regionName: n.regionName || "", regionType: n.regionType || type || ""};
}

/** Places per kind, to tell next minute which places are new. */
function placesOf(seen) {
  return new Map([...seen.kinds].map(([id, k]) => [id, k.places]));
}

/**
 * What to write: the catalog documents that are new or changed. cache is the catalog as stored, {kinds, fields}, each
 * a map of id to data; seen comes from observe; prev is placesOf a minute ago, or null after a cold start, when no
 * place counts as a start. Returns writes ({section: "kinds" | "fields", id, data}) and news, lines for the log.
 */
function plan(cache, seen, prev, now) {
  const at = new Date(now);
  const writes = [];
  const news = [];
  const ms = (d) => (d instanceof Date ? d.getTime() : 0);

  for (const [id, k] of seen.kinds) {
    const old = cache.kinds[id];
    const before = (prev && prev.get(id)) || new Set();
    const started = prev ? [...k.places].filter((p) => !before.has(p)) : [];
    const lastStart = started.length ? {...where(seen.names, started[0]), at} : (old && old.lastStart) || null;
    const n = k.places.size;
    if (!old) {
      writes.push({section: "kinds", id, data: {
        type: k.type, level: k.level, reason: k.reason, firstSeen: at, lastSeen: at,
        starts: started.length, peakPlaces: n, placesNow: n, example: k.example, lastStart, sample: k.sample,
      }});
      const e = k.example;
      news.push(`new kind "${id}" in ${e.regionName || "region"} ${e.regionId}: ${k.sample}`);
      continue;
    }
    const stale = now - ms(old.lastSeen) >= KIND_HEARTBEAT;
    if (started.length || n > (old.peakPlaces || 0) || !old.placesNow || stale) {
      writes.push({section: "kinds", id, data: {
        ...old, lastSeen: at, starts: (old.starts || 0) + started.length, peakPlaces: Math.max(old.peakPlaces || 0, n),
        placesNow: n, lastStart,
      }});
    }
  }
  for (const [id, old] of Object.entries(cache.kinds)) {
    if (seen.kinds.has(id) || !old.placesNow) continue;
    // Over. It was on a minute ago if prev says so; after a cold start, keep the last time it was written as on.
    writes.push({section: "kinds", id, data: {...old, placesNow: 0, lastSeen: prev && prev.has(id) ? at : old.lastSeen}});
  }

  let count = Object.keys(cache.fields).length;
  let full = false;
  for (const [path, example] of seen.fields) {
    const id = docId(path);
    const old = cache.fields[id];
    if (!old) {
      if (count >= MAX_FIELDS) {
        full = true;
        continue;
      }
      count++;
      writes.push({section: "fields", id, data: {path, firstSeen: at, lastSeen: at, example}});
      news.push(`new field ${path}: ${example || "(empty)"}`);
    } else if (!old.example && example) {
      writes.push({section: "fields", id, data: {...old, lastSeen: at, example}});
      news.push(`first value of ${path}: ${example}`);
    } else if (now - ms(old.lastSeen) >= FIELD_HEARTBEAT) {
      writes.push({section: "fields", id, data: {...old, lastSeen: at}});
    }
  }
  if (full) news.push(`more than ${MAX_FIELDS} field names: new ones are not recorded`);
  return {writes, news};
}

module.exports = {observe, plan, placesOf, kindId, docId, KIND_HEARTBEAT, FIELD_HEARTBEAT, MAX_FIELDS};
