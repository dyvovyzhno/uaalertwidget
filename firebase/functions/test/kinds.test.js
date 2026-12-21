const test = require("node:test");
const assert = require("node:assert");
const {observe, plan, placesOf, kindId, docId, KIND_HEARTBEAT, FIELD_HEARTBEAT, MAX_FIELDS} = require("../kinds");

const alert = (regionId, type, ...levels) => ({
  regionId, regionType: "District", type,
  activeAlertLevels: levels.map((l) => (typeof l === "string" ? {alertLevel: l, reason: ""} : l)),
});
const region = (regionId, regionName, ...alerts) => ({regionId, regionName, regionType: "Community", activeAlerts: alerts});
const empty = () => ({kinds: {}, fields: {}});
const T = Date.UTC(2026, 11, 21, 8, 0);

/** Applies the writes to the cache, as index.js does after committing them. */
function apply(cache, writes) {
  for (const w of writes) cache[w.section][w.id] = w.data;
  return cache;
}

test("kind ids read well and are safe as document ids", () => {
  assert.strictEqual(kindId("AIR", "Yellow", ""), "AIR · Yellow");
  assert.strictEqual(kindId("ARTILLERY", "", ""), "ARTILLERY · -");
  assert.strictEqual(kindId("AIR", "Red", "КАБ/ракети"), "AIR · Red · КАБ∕ракети");
  assert.strictEqual(docId("__x__"), "___x___");
  assert.strictEqual(docId(""), "__");
});

test("observe: one kind per type, level and reason; a place counts once however often it is listed", () => {
  const district = alert("122", "AIR", "Red");
  const seen = observe([
    region("1313", "Вовчанська", alert("1313", "ARTILLERY", "Red"), alert("1313", "URBAN_FIGHTS"), district),
    region("122", "Чугуївський", district),
    region("1293", "Харків", alert("1293", "AIR", {alertLevel: "Yellow", reason: " Дрони "}), alert("1293", "AIR", "Red")),
  ]);
  assert.deepStrictEqual([...seen.kinds.keys()].sort(),
    ["AIR · Red", "AIR · Yellow · Дрони", "ARTILLERY · Red", "URBAN_FIGHTS · -"]);
  assert.deepStrictEqual([...seen.kinds.get("AIR · Red").places].sort(), ["122", "1293"]);
  const k = seen.kinds.get("AIR · Red");
  assert.deepStrictEqual(k.example, {regionId: "122", regionName: "Чугуївський", regionType: "Community"});
  assert.strictEqual(seen.kinds.get("AIR · Yellow · Дрони").reason, "Дрони");
  assert.match(k.sample, /"type":"AIR"/);
});

test("observe: every field path, with the first value that is not empty", () => {
  const seen = observe([
    region("1", "A", alert("1", "AIR", "Red")),
    region("2", "B", {...alert("2", "AIR", {alertLevel: "Red", reason: "ballistic"}), threats: [{kind: "kab"}]}),
  ]);
  assert.strictEqual(seen.fields.get("activeAlerts[].activeAlertLevels[].reason"), "ballistic");
  assert.strictEqual(seen.fields.get("activeAlerts[].threats[].kind"), "kab");
  assert.strictEqual(seen.fields.get("regionName"), "A");
  assert.ok(seen.fields.has("activeAlerts[].type"));
});

test("plan: the first run records every kind and field, and counts no starts", () => {
  const seen = observe([region("1293", "Харків", alert("1293", "AIR", "Yellow"))]);
  const {writes, news} = plan(empty(), seen, null, T);
  const kind = writes.find((w) => w.section === "kinds");
  assert.strictEqual(kind.id, "AIR · Yellow");
  assert.deepStrictEqual(
    {...kind.data, sample: undefined},
    {type: "AIR", level: "Yellow", reason: "", firstSeen: new Date(T), lastSeen: new Date(T), starts: 0,
      peakPlaces: 1, placesNow: 1, example: {regionId: "1293", regionName: "Харків", regionType: "Community"},
      lastStart: null, sample: undefined});
  assert.ok(writes.some((w) => w.section === "fields" && w.id === "activeAlerts[].activeAlertLevels[].alertLevel"));
  assert.match(news[0], /^new kind "AIR · Yellow" in Харків 1293/);
});

test("plan: starts, peaks and quiet minutes", () => {
  const one = observe([region("1", "A", alert("1", "AIR", "Red"))]);
  const two = observe([region("1", "A", alert("1", "AIR", "Red")), region("2", "B", alert("2", "AIR", "Red"))]);
  const cache = apply(empty(), plan(empty(), one, null, T).writes);

  // Nothing new a minute later: nothing to write.
  assert.deepStrictEqual(plan(cache, one, placesOf(one), T + 60000).writes, []);

  // Place 2 joins: one start, a new peak.
  let r = plan(cache, two, placesOf(one), T + 120000);
  assert.strictEqual(r.writes.length, 1);
  assert.strictEqual(r.writes[0].data.starts, 1);
  assert.strictEqual(r.writes[0].data.peakPlaces, 2);
  assert.deepStrictEqual(r.writes[0].data.lastStart, {regionId: "2", regionName: "B", regionType: "Community", at: new Date(T + 120000)});
  apply(cache, r.writes);

  // Still on, quiet: written again only once lastSeen is old enough.
  assert.deepStrictEqual(plan(cache, two, placesOf(two), T + 180000).writes, []);
  r = plan(cache, two, placesOf(two), T + 120000 + KIND_HEARTBEAT);
  assert.strictEqual(r.writes.length, 1);
  assert.strictEqual(r.writes[0].data.starts, 1);
  assert.deepStrictEqual(r.writes[0].data.lastSeen, new Date(T + 120000 + KIND_HEARTBEAT));
});

test("plan: a kind that is over is written once with no places", () => {
  const red = observe([region("1", "A", alert("1", "AIR", "Red"))]);
  const yellow = observe([region("1", "A", alert("1", "AIR", "Yellow"))]);
  const cache = apply(empty(), plan(empty(), red, null, T).writes);
  const r = plan(cache, yellow, placesOf(red), T + 60000);
  const over = r.writes.find((w) => w.id === "AIR · Red");
  assert.strictEqual(over.data.placesNow, 0);
  assert.deepStrictEqual(over.data.lastSeen, new Date(T + 60000));
  const back = r.writes.find((w) => w.id === "AIR · Yellow");
  assert.strictEqual(back.data.starts, 1);
  apply(cache, r.writes);
  assert.strictEqual(plan(cache, yellow, placesOf(yellow), T + 120000).writes.length, 0);
});

test("plan: a field gets its first real value, and a heartbeat now and then", () => {
  const blank = observe([region("1", "A", alert("1", "AIR", "Red"))]);
  const filled = observe([region("1", "A", alert("1", "AIR", {alertLevel: "Red", reason: "ballistic"}))]);
  const cache = apply(empty(), plan(empty(), blank, null, T).writes);
  const path = "activeAlerts[].activeAlertLevels[].reason";
  assert.strictEqual(cache.fields[path].example, "");
  const r = plan(cache, filled, placesOf(blank), T + 60000);
  const f = r.writes.find((w) => w.id === path);
  assert.strictEqual(f.data.example, "ballistic");
  assert.ok(r.news.includes(`first value of ${path}: ballistic`));
  assert.ok(r.news.some((n) => n.startsWith('new kind "AIR · Red · ballistic"')));
  apply(cache, r.writes);
  const later = plan(cache, filled, placesOf(filled), T + 60000 + FIELD_HEARTBEAT).writes;
  assert.ok(later.some((w) => w.id === path && w.data.example === "ballistic"));
});

test("plan: field names stop at the limit", () => {
  const many = observe([{regionId: "1", activeAlerts: [{type: "AIR", regionId: "1"}],
    extra: Object.fromEntries(Array.from({length: MAX_FIELDS + 10}, (_, i) => [`k${i}`, i]))}]);
  const r = plan(empty(), many, null, T);
  assert.strictEqual(r.writes.filter((w) => w.section === "fields").length, MAX_FIELDS);
  assert.match(r.news.at(-1), /new ones are not recorded/);
});
