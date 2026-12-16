import type { EncryptedSyncEnvelope, SyncEntityType } from "./spec";

export type E2eeScope = "record" | "vault" | "pocket" | "blob";

export const E2EE_HKDF_SALT = "yorozuya-e2ee-v1";
export const E2EE_HANDOFF_SALT = "yorozuya-handoff-v1";
export const E2EE_KEY_VERSION = 1;

const BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
const encoder = new TextEncoder();
const decoder = new TextDecoder();

export function scopeForEntityType(entityType: SyncEntityType): E2eeScope {
  switch (entityType) {
    case "record":
      return "record";
    case "vault_item":
      return "vault";
    case "pocket_config":
      return "pocket";
  }
}

export function buildSyncAad(
  userId: string,
  entityType: SyncEntityType | "blob",
  entityId: string,
  keyVersion: number = E2EE_KEY_VERSION,
): Uint8Array {
  return encoder.encode(`${userId}:${entityType}:${entityId}:${keyVersion}`);
}

export function bytesToBase64(bytes: Uint8Array): string {
  if (typeof Buffer !== "undefined") {
    return Buffer.from(bytes).toString("base64");
  }
  let binary = "";
  for (let i = 0; i < bytes.length; i += 1) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary);
}

export function base64ToBytes(b64: string): Uint8Array {
  if (typeof Buffer !== "undefined") {
    return new Uint8Array(Buffer.from(b64, "base64"));
  }
  const binary = atob(b64);
  const out = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i += 1) {
    out[i] = binary.charCodeAt(i);
  }
  return out;
}

export function bytesToHex(bytes: Uint8Array): string {
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}

export function hexToBytes(hex: string): Uint8Array {
  const clean = hex.trim().toLowerCase();
  if (clean.length % 2 !== 0) {
    throw new Error("Invalid hex length");
  }
  const out = new Uint8Array(clean.length / 2);
  for (let i = 0; i < out.length; i += 1) {
    out[i] = parseInt(clean.slice(i * 2, i * 2 + 2), 16);
  }
  return out;
}

function toArrayBuffer(bytes: Uint8Array): ArrayBuffer {
  return bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength) as ArrayBuffer;
}

export async function sha256Hex(bytes: Uint8Array): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", toArrayBuffer(bytes));
  return bytesToHex(new Uint8Array(digest));
}

export function generateSyncMasterKey(): Uint8Array {
  const key = new Uint8Array(32);
  crypto.getRandomValues(key);
  return key;
}

/**
 * Encodes 32-byte SMK into RFC 4648 Base32 (no padding), grouped in 4s with `YORO-` prefix.
 */
export function encodeRecoveryKey(smk: Uint8Array): string {
  if (smk.length !== 32) {
    throw new Error("Sync Master Key must be 32 bytes");
  }
  let bits = 0;
  let value = 0;
  let raw = "";
  for (let i = 0; i < smk.length; i += 1) {
    value = (value << 8) | smk[i];
    bits += 8;
    while (bits >= 5) {
      raw += BASE32_ALPHABET[(value >>> (bits - 5)) & 31];
      bits -= 5;
    }
  }
  if (bits > 0) {
    raw += BASE32_ALPHABET[(value << (5 - bits)) & 31];
  }
  const groups = raw.match(/.{1,4}/g) ?? [];
  return `YORO-${groups.join("-")}`;
}

export function decodeRecoveryKey(recoveryKey: string): Uint8Array {
  const cleaned = recoveryKey
    .trim()
    .toUpperCase()
    .replace(/^YORO-?/, "")
    .replace(/[\s-]+/g, "");

  if (cleaned.length !== 52) {
    throw new Error("Recovery Key 格式无效（长度应为 52 位 Base32 字符）");
  }

  let bits = 0;
  let value = 0;
  const out: number[] = [];
  for (let i = 0; i < cleaned.length; i += 1) {
    const idx = BASE32_ALPHABET.indexOf(cleaned[i]);
    if (idx < 0) {
      throw new Error(`Recovery Key 包含非法字符: ${cleaned[i]}`);
    }
    value = (value << 5) | idx;
    bits += 5;
    if (bits >= 8) {
      out.push((value >>> (bits - 8)) & 0xff);
      bits -= 8;
    }
  }
  if (out.length !== 32) {
    throw new Error("Recovery Key 解码字节长度异常");
  }
  return new Uint8Array(out);
}

export async function deriveSubKey(smk: Uint8Array, scope: E2eeScope): Promise<Uint8Array> {
  if (smk.length !== 32) {
    throw new Error("Sync Master Key must be 32 bytes");
  }
  const baseKey = await crypto.subtle.importKey("raw", toArrayBuffer(smk), "HKDF", false, [
    "deriveBits",
  ]);
  const bits = await crypto.subtle.deriveBits(
    {
      name: "HKDF",
      hash: "SHA-256",
      salt: toArrayBuffer(encoder.encode(E2EE_HKDF_SALT)),
      info: toArrayBuffer(encoder.encode(scope)),
    },
    baseKey,
    256,
  );
  return new Uint8Array(bits);
}

export async function encryptBytesWithSubKey(params: {
  subKey: Uint8Array;
  plaintext: Uint8Array;
  aad: Uint8Array;
  iv?: Uint8Array;
}): Promise<{ iv: Uint8Array; ciphertext: Uint8Array; ciphertextSha256: string }> {
  const iv = params.iv ?? crypto.getRandomValues(new Uint8Array(12));
  if (iv.length !== 12) {
    throw new Error("AES-GCM IV must be 12 bytes");
  }
  const aesKey = await crypto.subtle.importKey(
    "raw",
    toArrayBuffer(params.subKey),
    { name: "AES-GCM" },
    false,
    ["encrypt"],
  );
  const encrypted = await crypto.subtle.encrypt(
    {
      name: "AES-GCM",
      iv: toArrayBuffer(iv),
      additionalData: toArrayBuffer(params.aad),
      tagLength: 128,
    },
    aesKey,
    toArrayBuffer(params.plaintext),
  );
  const ciphertext = new Uint8Array(encrypted);
  const ciphertextSha256 = await sha256Hex(ciphertext);
  return { iv, ciphertext, ciphertextSha256 };
}

export async function decryptBytesWithSubKey(params: {
  subKey: Uint8Array;
  iv: Uint8Array;
  ciphertext: Uint8Array;
  aad: Uint8Array;
}): Promise<Uint8Array> {
  const aesKey = await crypto.subtle.importKey(
    "raw",
    toArrayBuffer(params.subKey),
    { name: "AES-GCM" },
    false,
    ["decrypt"],
  );
  const plain = await crypto.subtle.decrypt(
    {
      name: "AES-GCM",
      iv: toArrayBuffer(params.iv),
      additionalData: toArrayBuffer(params.aad),
      tagLength: 128,
    },
    aesKey,
    toArrayBuffer(params.ciphertext),
  );
  return new Uint8Array(plain);
}

export async function encryptSyncEntity(params: {
  smk: Uint8Array;
  userId: string;
  entityType: SyncEntityType;
  entityId: string;
  payload: unknown;
  updatedAt: string;
  deletedAt: string | null;
  keyVersion?: number;
  iv?: Uint8Array;
}): Promise<EncryptedSyncEnvelope> {
  const keyVersion = params.keyVersion ?? E2EE_KEY_VERSION;
  const subKey = await deriveSubKey(params.smk, scopeForEntityType(params.entityType));
  const plaintext = encoder.encode(JSON.stringify(params.payload));
  const aad = buildSyncAad(params.userId, params.entityType, params.entityId, keyVersion);
  const { iv, ciphertext, ciphertextSha256 } = await encryptBytesWithSubKey({
    subKey,
    plaintext,
    aad,
    iv: params.iv,
  });
  return {
    id: params.entityId,
    entityType: params.entityType,
    keyVersion,
    ivBase64: bytesToBase64(iv),
    ciphertextBase64: bytesToBase64(ciphertext),
    ciphertextSha256,
    updatedAt: params.updatedAt,
    deletedAt: params.deletedAt,
  };
}

export async function decryptSyncEntity<T = unknown>(params: {
  smk: Uint8Array;
  userId: string;
  envelope: EncryptedSyncEnvelope;
}): Promise<T> {
  const subKey = await deriveSubKey(params.smk, scopeForEntityType(params.envelope.entityType));
  const iv = base64ToBytes(params.envelope.ivBase64);
  const ciphertext = base64ToBytes(params.envelope.ciphertextBase64);
  const actualSha = await sha256Hex(ciphertext);
  if (actualSha !== params.envelope.ciphertextSha256) {
    throw new Error("密文校验和不匹配，数据可能已损坏");
  }
  const aad = buildSyncAad(
    params.userId,
    params.envelope.entityType,
    params.envelope.id,
    params.envelope.keyVersion,
  );
  const plainBytes = await decryptBytesWithSubKey({ subKey, iv, ciphertext, aad });
  return JSON.parse(decoder.decode(plainBytes)) as T;
}

export async function encryptBinaryBlob(params: {
  smk: Uint8Array;
  userId: string;
  blobId: string;
  bytes: Uint8Array;
  keyVersion?: number;
  iv?: Uint8Array;
}): Promise<{ ivBase64: string; ciphertext: Uint8Array; ciphertextSha256: string }> {
  const keyVersion = params.keyVersion ?? E2EE_KEY_VERSION;
  const subKey = await deriveSubKey(params.smk, "blob");
  const aad = buildSyncAad(params.userId, "blob", params.blobId, keyVersion);
  const { iv, ciphertext, ciphertextSha256 } = await encryptBytesWithSubKey({
    subKey,
    plaintext: params.bytes,
    aad,
    iv: params.iv,
  });
  return {
    ivBase64: bytesToBase64(iv),
    ciphertext,
    ciphertextSha256,
  };
}

export async function decryptBinaryBlob(params: {
  smk: Uint8Array;
  userId: string;
  blobId: string;
  ivBase64: string;
  ciphertext: Uint8Array;
  ciphertextSha256?: string;
  keyVersion?: number;
}): Promise<Uint8Array> {
  if (params.ciphertextSha256) {
    const actual = await sha256Hex(params.ciphertext);
    if (actual !== params.ciphertextSha256) {
      throw new Error("密文附件校验和不匹配");
    }
  }
  const keyVersion = params.keyVersion ?? E2EE_KEY_VERSION;
  const subKey = await deriveSubKey(params.smk, "blob");
  const aad = buildSyncAad(params.userId, "blob", params.blobId, keyVersion);
  return decryptBytesWithSubKey({
    subKey,
    iv: base64ToBytes(params.ivBase64),
    ciphertext: params.ciphertext,
    aad,
  });
}

// --- ECDH P-256 Device Key Handoff ---

export interface HandoffKeyPair {
  privateKey: CryptoKey;
  publicKeyX963Base64: string;
}

export async function generateHandoffKeyPair(): Promise<HandoffKeyPair> {
  const kp = await crypto.subtle.generateKey(
    { name: "ECDH", namedCurve: "P-256" },
    true,
    ["deriveBits"],
  );
  const rawPub = new Uint8Array(await crypto.subtle.exportKey("raw", kp.publicKey));
  return {
    privateKey: kp.privateKey,
    publicKeyX963Base64: bytesToBase64(rawPub),
  };
}

async function deriveHandoffAesKey(
  privateKey: CryptoKey,
  peerPublicKeyX963Base64: string,
  handoffCode: string,
): Promise<Uint8Array> {
  const peerPub = await crypto.subtle.importKey(
    "raw",
    toArrayBuffer(base64ToBytes(peerPublicKeyX963Base64)),
    { name: "ECDH", namedCurve: "P-256" },
    false,
    [],
  );
  const sharedBits = await crypto.subtle.deriveBits(
    { name: "ECDH", public: peerPub },
    privateKey,
    256,
  );
  const hkdfKey = await crypto.subtle.importKey("raw", sharedBits, "HKDF", false, ["deriveBits"]);
  const derived = await crypto.subtle.deriveBits(
    {
      name: "HKDF",
      hash: "SHA-256",
      salt: toArrayBuffer(encoder.encode(E2EE_HANDOFF_SALT)),
      info: toArrayBuffer(encoder.encode(handoffCode.trim().toUpperCase())),
    },
    hkdfKey,
    256,
  );
  return new Uint8Array(derived);
}

export async function wrapSmkForHandoff(params: {
  smk: Uint8Array;
  receiverPublicKeyX963Base64: string;
  handoffCode: string;
}): Promise<{ senderPublicKeyX963Base64: string; ivBase64: string; ciphertextBase64: string }> {
  const senderKp = await generateHandoffKeyPair();
  const aesKey = await deriveHandoffAesKey(
    senderKp.privateKey,
    params.receiverPublicKeyX963Base64,
    params.handoffCode,
  );
  const aad = encoder.encode(`handoff:${params.handoffCode.trim().toUpperCase()}`);
  const { iv, ciphertext } = await encryptBytesWithSubKey({
    subKey: aesKey,
    plaintext: params.smk,
    aad,
  });
  return {
    senderPublicKeyX963Base64: senderKp.publicKeyX963Base64,
    ivBase64: bytesToBase64(iv),
    ciphertextBase64: bytesToBase64(ciphertext),
  };
}

export async function unwrapSmkFromHandoff(params: {
  receiverPrivateKey: CryptoKey;
  senderPublicKeyX963Base64: string;
  handoffCode: string;
  ivBase64: string;
  ciphertextBase64: string;
}): Promise<Uint8Array> {
  const aesKey = await deriveHandoffAesKey(
    params.receiverPrivateKey,
    params.senderPublicKeyX963Base64,
    params.handoffCode,
  );
  const aad = encoder.encode(`handoff:${params.handoffCode.trim().toUpperCase()}`);
  return decryptBytesWithSubKey({
    subKey: aesKey,
    iv: base64ToBytes(params.ivBase64),
    ciphertext: base64ToBytes(params.ciphertextBase64),
    aad,
  });
}
