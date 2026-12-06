import assert from "node:assert/strict";
import test from "node:test";
import {
  buildDateKeys,
  clampOccurredAt,
  computeHeatmapLevel,
  estimateAiCostMicroUsd,
  formatDateKey,
  formatUtcDateKey,
} from "../ai-usage";

test("estimateAiCostMicroUsd calculates known models and large token counts safely", () => {
  // gemini-2.5-flash: input $0.30/1M, output $2.50/1M
  assert.equal(estimateAiCostMicroUsd("gemini-2.5-flash", 100_000, 10_000), 55_000);
  assert.equal(estimateAiCostMicroUsd("models/gemini-2.5-flash", 100_000, 10_000), 55_000);
  // gpt-4o-mini: input $0.15/1M, output $0.60/1M
  assert.equal(estimateAiCostMicroUsd("gpt-4o-mini", 1_000_000, 500_000), 450_000);
  // large token count exceeds 32-bit int max (stored as PostgreSQL bigint)
  assert.equal(estimateAiCostMicroUsd("claude-opus-4", 10_000_000, 40_000_000), 3_150_000_000);
  assert.equal(estimateAiCostMicroUsd("gemini-2.5-pro", 0, 0), 0);
  assert.equal(estimateAiCostMicroUsd("gpt-4o", -100, -50), 0);
});

test("buildDateKeys and formatDateKey respect timezone offset", () => {
  const fixedNow = new Date("2026-12-06T16:30:00Z"); // UTC 12/06, JST (UTC+9, offset=-540) 12/07 01:30
  assert.equal(formatUtcDateKey(fixedNow), "2026-12-06");
  assert.equal(formatDateKey(fixedNow, -540), "2026-12-07");
  assert.deepEqual(buildDateKeys(3, fixedNow, -540), [
    "2026-12-05",
    "2026-12-06",
    "2026-12-07",
  ]);
});

test("clampOccurredAt rejects far future and ancient timestamps", () => {
  const now = new Date("2026-12-06T12:00:00Z");
  const future = clampOccurredAt("2030-01-01T00:00:00Z", now);
  assert.equal(future.getTime(), now.getTime() + 5 * 60_000);
  const invalid = clampOccurredAt("not-a-date", now);
  assert.equal(invalid.getTime(), now.getTime());
});

test("computeHeatmapLevel maps ratio to 0..4 levels cleanly", () => {
  assert.equal(computeHeatmapLevel(0, 1000), 0);
  assert.equal(computeHeatmapLevel(50, 1000), 1);
  assert.equal(computeHeatmapLevel(250, 1000), 2);
  assert.equal(computeHeatmapLevel(500, 1000), 3);
  assert.equal(computeHeatmapLevel(900, 1000), 4);
  assert.equal(computeHeatmapLevel(100, 0), 0);
});
