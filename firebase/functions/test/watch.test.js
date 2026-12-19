const test = require("node:test");
const assert = require("node:assert");
const {activeSignatures, changes, suspicious} = require("../watch");

const region = (id, ...alerts) => ({regionId: id, activeAlerts: alerts});
const air = (...levels) => ({type: "AIR", activeAlertLevels: levels.map((l) => ({alertLevel: l}))});

test("signatures of active regions", () => {
  const s = activeSignatures([region("1293", air("Yellow")), region("5", air(), {type: "ARTILLERY"}), region("7")]);
  assert.deepStrictEqual(s, {"1293": "AIR:Yellow", "5": "AIR|ARTILLERY"});
});

test("starts, ends and level changes are changes; the rest is not", () => {
  const prev = {"1": "AIR:Yellow", "2": "AIR", "3": "AIR"};
  const now = {"1": "AIR:Red", "3": "AIR", "4": "AIR"};
  const c = changes(prev, now).sort((a, b) => a.id.localeCompare(b.id));
  assert.deepStrictEqual(c, [{id: "1", sig: "AIR:Red"}, {id: "2", sig: ""}, {id: "4", sig: "AIR"}]);
});

test("an empty list after a non-empty one is suspicious", () => {
  assert.strictEqual(suspicious({"1": "AIR"}, {}), true);
  assert.strictEqual(suspicious({}, {}), false);
  assert.strictEqual(suspicious({"1": "AIR"}, {"2": "AIR"}), false);
});
