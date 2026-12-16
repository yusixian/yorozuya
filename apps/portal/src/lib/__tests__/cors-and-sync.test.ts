import assert from "node:assert/strict";
import test from "node:test";
import { buildCorsHeaders, parseAllowedCorsOrigins, resolveCorsOrigin } from "../cors";

test("parseAllowedCorsOrigins parses comma-separated list and trims trailing slashes", () => {
  const origins = parseAllowedCorsOrigins("https://web.example.com/, https://app.example.com ");
  assert.deepEqual(origins, ["https://web.example.com", "https://app.example.com"]);
});

test("resolveCorsOrigin matches allowed origin and rejects unknown origin", () => {
  assert.equal(
    resolveCorsOrigin("https://web.example.com/", "https://web.example.com"),
    "https://web.example.com",
  );
  assert.equal(resolveCorsOrigin("https://evil.example.com", "https://web.example.com"), null);
  assert.equal(resolveCorsOrigin(null, "https://web.example.com"), null);
});

test("buildCorsHeaders sets credentials and vary origin", () => {
  const headers = buildCorsHeaders("https://web.example.com");
  assert.equal(headers["Access-Control-Allow-Origin"], "https://web.example.com");
  assert.equal(headers["Access-Control-Allow-Credentials"], "true");
  assert.equal(headers.Vary, "Origin");
});
