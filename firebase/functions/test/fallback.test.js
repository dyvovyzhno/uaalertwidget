const test = require("node:test");
const assert = require("node:assert");
const {makeFallback, slim, EVERY, KEEP} = require("../fallback");

const region = (id) => ({
  regionId: id, regionType: "Community", regionName: "Громада", regionEngName: "Community", lastUpdate: "2026-12-22T07:09:18Z",
  activeAlerts: [{
    regionId: id, regionType: "Community", type: "AIR", lastUpdate: "2026-12-22T07:09:18Z",
    activeAlertLevels: [{alertLevel: "Red", reason: "", createdAt: "2026-12-22T07:09:18.3Z"}],
  }],
});

/** A fallback on a clock that the test moves, with a source that gives what the test sets (an Error: it fails). */
function setup() {
  const s = {now: 1000000, asked: 0, gives: [region("1293")], errors: 0};
  s.answer = makeFallback(async () => {
    s.asked++;
    if (s.gives instanceof Error) throw s.gives;
    return s.gives;
  }, () => s.now, () => s.errors++);
  return s;
}

test("keeps what the app reads, under the same names", () => {
  assert.deepStrictEqual(slim([region("1293")]), [{
    regionId: "1293", lastUpdate: "2026-12-22T07:09:18Z",
    activeAlerts: [{
      regionId: "1293", type: "AIR", lastUpdate: "2026-12-22T07:09:18Z",
      activeAlertLevels: [{alertLevel: "Red", createdAt: "2026-12-22T07:09:18.3Z"}],
    }],
  }]);
  assert.deepStrictEqual(slim([{regionId: 5}]), [{regionId: "5", lastUpdate: undefined, activeAlerts: []}]);
});

test("asks Ukraine Alarm once a minute, however many phones ask", async () => {
  const s = setup();
  const first = await Promise.all([s.answer(), s.answer(), s.answer()]);
  assert.strictEqual(s.asked, 1);
  for (const a of first) assert.strictEqual(a.status, 200);
  assert.strictEqual(first[0].body.at, 1000000);

  s.now += EVERY - 1;
  assert.strictEqual((await s.answer()).body.at, 1000000);
  assert.strictEqual(s.asked, 1);
  s.now += 1;
  assert.strictEqual((await s.answer()).body.at, 1000000 + EVERY);
  assert.strictEqual(s.asked, 2);
});

test("a cache keeps an answer only until the next request", async () => {
  const s = setup();
  assert.strictEqual((await s.answer()).seconds, 60);
  s.now += 45500;
  assert.strictEqual((await s.answer()).seconds, 14);
  s.now += EVERY - 45500 - 200;
  assert.strictEqual((await s.answer()).seconds, 1);
});

test("while Ukraine Alarm fails, gives the last list with its real time, and none once it is old", async () => {
  const s = setup();
  await s.answer();
  s.gives = new Error("HTTP 429");
  s.now += KEEP;
  const kept = await s.answer();
  assert.strictEqual(kept.status, 200);
  assert.strictEqual(kept.body.at, 1000000);
  assert.strictEqual(s.errors, 1);

  s.now += 1000;
  assert.strictEqual((await s.answer()).status, 503);
  assert.strictEqual(s.asked, 2, "a failure is not asked again before the minute is over");

  s.gives = [region("1293")];
  s.now += EVERY;
  assert.strictEqual((await s.answer()).status, 200);
});

test("an empty list is a failure, not all clear", async () => {
  const s = setup();
  s.gives = [];
  assert.strictEqual((await s.answer()).status, 503);
  s.now += EVERY;
  s.gives = {error: "?"};
  assert.strictEqual((await s.answer()).status, 503);
});
