import assert from "node:assert/strict";
import test from "node:test";
import {
  buildDateKeys,
  computeHeatmapLevel,
  estimateAiCostMicroUsd,
  formatUtcDateKey,
} from "../ai-usage";

test("estimateAiCostMicroUsd calculates known models accurately", () => {
  // gemini-2.5-flash: input $0.30/1M, output $2.50/1M
  // 100,000 in + 10,000 out => 30,000 + 25,000 = 55,000 microUSD ($0.055)
  assert.equal(estimateAiCostMicroUsd("gemini-2.5-flash", 100_000, 10_000), 55_000);
  // strips models/ prefix
  assert.equal(estimateAiCostMicroUsd("models/gemini-2.5-flash", 100_000, 10_000), 55_000);
  // gpt-4o-mini: input $0.15/1M, output $0.60/1M
  assert.equal(estimateAiCostMicroUsd("gpt-4o-mini", 1_000_000, 500_000), 450_000);
  // zero tokens => 0 cost
  assert.equal(estimateAiCostMicroUsd("gemini-2.5-pro", 0, 0), 0);
  // negative inputs clamped to 0
  assert.equal(estimateAiCostMicroUsd("gpt-4o", -100, -50), 0);
});

test("buildDateKeys returns consecutive UTC dates ending on today", () => {
  const fixedNow = new Date("2026-12-06T14:30:00Z");
  const keys = buildDateKeys(5, fixedNow);
  assert.deepEqual(keys, [
    "2026-12-02",
    "2026-12-03",
    "2026-12-04",
    "2026-12-05",
    "2026-12-06",
  ]);
  assert.equal(formatUtcDateKey(fixedNow), "2026-12-06");
});

test("computeHeatmapLevel maps ratio to 0..4 levels cleanly", () => {
  assert.equal(computeHeatmapLevel(0, 1000), 0);
  assert.equal(computeHeatmapLevel(50, 1000), 1);
  assert.equal(computeHeatmapLevel(250, 1000), 2);
  assert.equal(computeHeatmapLevel(500, 1000), 3);
  assert.equal(computeHeatmapLevel(900, 1000), 4);
  assert.equal(computeHeatmapLevel(100, 0), 0);
});
