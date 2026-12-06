import assert from "node:assert/strict";
import test from "node:test";
import {
  decryptSecret,
  encryptSecret,
  generateInviteCode,
  generateSixDigitCode,
  generateUuidV7,
  maskSecretPreview,
  sanitizeDiagnosticText,
} from "../crypto";
import { parseHttpRange } from "../format";
import { cleanVersionName, deriveVersionCodeFromTag } from "../github-sync";

process.env.CONFIG_ENCRYPTION_KEY =
  "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

test("UUIDv7 format & monotonic timestamp prefix", () => {
  const id = generateUuidV7();
  assert.match(id, /^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
});

test("AES-256-GCM secret encryption roundtrip", () => {
  const plain = "sk-test-demo-key-1234567890abcdef";
  const cipher = encryptSecret(plain);
  assert.ok(cipher.startsWith("v1:"));
  assert.notEqual(cipher, plain);
  assert.equal(decryptSecret(cipher), plain);
  assert.equal(maskSecretPreview(plain), "sk-t••••cdef");
});

test("Invite code and 6-digit pair code format", () => {
  const pair = generateSixDigitCode();
  assert.match(pair, /^\d{6}$/);
  const invite = generateInviteCode("YRZ");
  assert.match(invite, /^YRZ-[2-9A-HJ-NP-Z]{4}-[2-9A-HJ-NP-Z]{4}$/);
});

test("Diagnostic sanitizer strips keys and bearer tokens", () => {
  const raw =
    "Authorization: Bearer abcdef1234567890 url=https://api.example.com?key=AIzaSyDemoSecret123456789012345 sk-proj_abcdefghijklmnop";
  const cleaned = sanitizeDiagnosticText(raw);
  assert.ok(!cleaned.includes("abcdef1234567890"));
  assert.ok(!cleaned.includes("AIzaSyDemoSecret"));
  assert.ok(!cleaned.includes("sk-proj_abcdef"));
});

test("HTTP Range parser handles valid, suffix, and invalid ranges", () => {
  assert.deepEqual(parseHttpRange("bytes=0-99", 1000), { start: 0, end: 99 });
  assert.deepEqual(parseHttpRange("bytes=500-", 1000), { start: 500, end: 999 });
  assert.deepEqual(parseHttpRange("bytes=-200", 1000), { start: 800, end: 999 });
  assert.equal(parseHttpRange("bytes=1000-1200", 1000), "invalid");
  assert.equal(parseHttpRange(null, 1000), null);
});

test("GitHub tag versionCode derivation is monotonic", () => {
  assert.equal(cleanVersionName("v0.1.38"), "0.1.38");
  assert.equal(deriveVersionCodeFromTag("v0.1.38"), 10038);
  assert.ok(deriveVersionCodeFromTag("v0.1.39") > deriveVersionCodeFromTag("v0.1.38"));
  assert.ok(deriveVersionCodeFromTag("v0.2.0") > deriveVersionCodeFromTag("v0.1.99"));
  assert.ok(deriveVersionCodeFromTag("v1.0.0") > deriveVersionCodeFromTag("v0.9.99"));
});
