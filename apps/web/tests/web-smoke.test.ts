import { getBuiltinPresets, gregorianToJapaneseEra } from "@yorozuya/core";
import { describe, expect, it } from "vitest";

describe("@yorozuya/web core integration", () => {
  it("consumes SSOT presets and pocket utilities cleanly", () => {
    expect(getBuiltinPresets("vision").length).toBeGreaterThan(0);
    expect(gregorianToJapaneseEra(2026)?.displayJa).toBe("令和8年");
  });
});
