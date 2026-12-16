import { describe, expect, it } from "vitest";
import vectorsFixture from "../../spec/fixtures/e2ee-test-vectors.json";
import {
  base64ToBytes,
  buildGeminiPayload,
  buildOpenAiPayload,
  buildSyncAad,
  bytesToBase64,
  bytesToHex,
  calculateJapanTax,
  convertAreaFromSqm,
  convertAreaFromTatami,
  decodeRecoveryKey,
  decryptBinaryBlob,
  decryptBytesWithSubKey,
  decryptSyncEntity,
  deriveSubKey,
  encodeRecoveryKey,
  encryptBinaryBlob,
  encryptBytesWithSubKey,
  encryptSyncEntity,
  extractDeltaFromSseJson,
  generateHandoffKeyPair,
  generateSyncMasterKey,
  generateUuidV7,
  getBuiltinPresets,
  getPresetById,
  gregorianToJapaneseEra,
  hexToBytes,
  japaneseEraToGregorian,
  redactSecret,
  unwrapSmkFromHandoff,
  wrapSmkForHandoff,
} from "../src";

describe("@yorozuya/core E2EE cross-platform vectors", () => {
  const smk = hexToBytes(vectorsFixture.smkHex);

  it("encodes and decodes recovery key identically to canonical fixture", () => {
    const encoded = encodeRecoveryKey(smk);
    expect(encoded).toBe(vectorsFixture.recoveryKey);
    const decoded = decodeRecoveryKey(encoded);
    expect(bytesToHex(decoded)).toBe(vectorsFixture.smkHex);

    // Tolerates whitespace and lowercase
    const decodedMessy = decodeRecoveryKey(encoded.toLowerCase().replace(/-/g, " "));
    expect(bytesToHex(decodedMessy)).toBe(vectorsFixture.smkHex);
  });

  it("matches every HKDF subkey and AES-256-GCM vector in e2ee-test-vectors.json", async () => {
    for (const vec of vectorsFixture.vectors) {
      const subKey = await deriveSubKey(smk, vec.scope as "record" | "vault" | "pocket" | "blob");
      expect(bytesToHex(subKey)).toBe(vec.subKeyHex);

      const iv = hexToBytes(vec.ivHex);
      const plaintext = base64ToBytes(vec.plaintextBase64);
      const aad = buildSyncAad(
        vec.userId,
        vec.entityType as "record" | "vault_item" | "pocket_config" | "blob",
        vec.entityId,
        vec.keyVersion,
      );

      const sealed = await encryptBytesWithSubKey({ subKey, plaintext, aad, iv });
      expect(bytesToBase64(sealed.ciphertext)).toBe(vec.ciphertextBase64);
      expect(sealed.ciphertextSha256).toBe(vec.ciphertextSha256);

      const opened = await decryptBytesWithSubKey({
        subKey,
        iv,
        ciphertext: base64ToBytes(vec.ciphertextBase64),
        aad,
      });
      expect(bytesToBase64(opened)).toBe(vec.plaintextBase64);
    }
  });

  it("round-trips sync entities and binary blobs with tamper detection", async () => {
    const randomSmk = generateSyncMasterKey();
    const payload = {
      title: "港区役所 転入届メモ",
      addressJa: "東京都港区芝公園1-1-1",
    };

    const envelope = await encryptSyncEntity({
      smk: randomSmk,
      userId: "user-001",
      entityType: "vault_item",
      entityId: generateUuidV7(),
      payload,
      updatedAt: "2026-12-13T00:00:00.000Z",
      deletedAt: null,
    });

    const decrypted = await decryptSyncEntity<typeof payload>({
      smk: randomSmk,
      userId: "user-001",
      envelope,
    });
    expect(decrypted).toEqual(payload);

    // Tampering AAD (wrong userId) must fail authentication
    await expect(
      decryptSyncEntity({ smk: randomSmk, userId: "user-other", envelope }),
    ).rejects.toThrow();

    // Binary blob round-trip
    const rawFile = new TextEncoder().encode("PDF-FAKE-BYTES-123456");
    const encBlob = await encryptBinaryBlob({
      smk: randomSmk,
      userId: "user-001",
      blobId: "blob-001",
      bytes: rawFile,
    });
    const decBlob = await decryptBinaryBlob({
      smk: randomSmk,
      userId: "user-001",
      blobId: "blob-001",
      ivBase64: encBlob.ivBase64,
      ciphertext: encBlob.ciphertext,
      ciphertextSha256: encBlob.ciphertextSha256,
    });
    expect(new TextDecoder().decode(decBlob)).toBe("PDF-FAKE-BYTES-123456");
  });

  it("performs ECDH P-256 key handoff wrap/unwrap", async () => {
    const smkLocal = generateSyncMasterKey();
    const receiver = await generateHandoffKeyPair();
    const code = "849201";

    const wrapped = await wrapSmkForHandoff({
      smk: smkLocal,
      receiverPublicKeyX963Base64: receiver.publicKeyX963Base64,
      handoffCode: code,
    });

    const recovered = await unwrapSmkFromHandoff({
      receiverPrivateKey: receiver.privateKey,
      senderPublicKeyX963Base64: wrapped.senderPublicKeyX963Base64,
      handoffCode: code,
      ivBase64: wrapped.ivBase64,
      ciphertextBase64: wrapped.ciphertextBase64,
    });

    expect(bytesToHex(recovered)).toBe(bytesToHex(smkLocal));
  });
});

describe("@yorozuya/core SSOT, AI Client & Pocket engines", () => {
  it("loads builtin presets from packages/spec/presets/prompts.json", () => {
    const presets = getBuiltinPresets();
    expect(presets.length).toBeGreaterThanOrEqual(5);
    expect(getPresetById("official-doc-bill")?.title).toBe("公文与账单");
    expect(generateUuidV7()).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
  });

  it("builds Gemini and OpenAI payloads and parses SSE deltas", () => {
    const req = {
      provider: {
        id: "p1",
        name: "Test",
        protocol: "openai_compatible" as const,
        baseUrl: "https://api.example.com/v1",
        defaultModel: "gpt-4o-mini",
        updatedAt: "2026-12-13T00:00:00.000Z",
      },
      systemPrompt: "sys",
      messages: [
        {
          role: "user" as const,
          text: "hello",
          images: [{ mimeType: "image/png", base64Data: "AAAA" }],
        },
      ],
    };

    const oa = buildOpenAiPayload(req);
    expect(oa.stream).toBe(true);
    const gm = buildGeminiPayload(req);
    expect(gm.contents).toBeDefined();

    expect(
      extractDeltaFromSseJson("openai_compatible", JSON.stringify({ choices: [{ delta: { content: "你好" } }] })),
    ).toBe("你好");
    expect(
      extractDeltaFromSseJson(
        "gemini_native",
        JSON.stringify({ candidates: [{ content: { parts: [{ text: "世界" }] } }] }),
      ),
    ).toBe("世界");
    expect(redactSecret("demo-secret-token-1234")).toBe("demo••••1234");
  });

  it("calculates Japan tax, era, and area conversions accurately", () => {
    expect(calculateJapanTax(5000, 0.1, false)).toEqual({
      baseAmount: 5000,
      taxRate: 0.1,
      taxAmount: 500,
      totalWithTax: 5500,
      taxFreeEligible: true,
    });
    expect(gregorianToJapaneseEra(2026)?.displayJa).toBe("令和8年");
    expect(japaneseEraToGregorian("令和", 8)).toBe(2026);
    expect(convertAreaFromSqm(33.05785).tsubo).toBe(10);
    expect(convertAreaFromTatami(6).tatamiEdo).toBe(6);
  });
});
