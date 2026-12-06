import crypto from "node:crypto";

const CIPHER_ALGO = "aes-256-gcm";
const CIPHER_PREFIX = "v1";

/**
 * 生成 RFC 9562 标准 UUIDv7（时间有序主键）。
 */
export function generateUuidV7(): string {
  const now = BigInt(Date.now());
  const rand = crypto.randomBytes(10);

  const bytes = Buffer.alloc(16);
  bytes[0] = Number((now >> 40n) & 0xffn);
  bytes[1] = Number((now >> 32n) & 0xffn);
  bytes[2] = Number((now >> 24n) & 0xffn);
  bytes[3] = Number((now >> 16n) & 0xffn);
  bytes[4] = Number((now >> 8n) & 0xffn);
  bytes[5] = Number(now & 0xffn);

  bytes[6] = (rand[0] & 0x0f) | 0x70;
  bytes[7] = rand[1];
  bytes[8] = (rand[2] & 0x3f) | 0x80;
  rand.copy(bytes, 9, 3, 10);

  const hex = bytes.toString("hex");
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

function resolveEncryptionKey(): Buffer {
  const raw = process.env.CONFIG_ENCRYPTION_KEY?.trim() || process.env.BETTER_AUTH_SECRET?.trim();
  if (!raw) {
    throw new Error("缺少环境变量 CONFIG_ENCRYPTION_KEY（或 BETTER_AUTH_SECRET）");
  }
  if (/^[0-9a-fA-F]{64}$/.test(raw)) {
    return Buffer.from(raw, "hex");
  }
  const b64 = Buffer.from(raw, "base64");
  if (b64.length === 32) {
    return b64;
  }
  return crypto.createHash("sha256").update(raw, "utf8").digest();
}

/**
 * 使用 AES-256-GCM 加密敏感密钥（API Key、S3 Secret 等），输出格式：v1:<iv>:<tag>:<ciphertext>
 */
export function encryptSecret(plaintext: string): string {
  const key = resolveEncryptionKey();
  const iv = crypto.randomBytes(12);
  const cipher = crypto.createCipheriv(CIPHER_ALGO, key, iv);
  const encrypted = Buffer.concat([cipher.update(plaintext, "utf8"), cipher.final()]);
  const tag = cipher.getAuthTag();
  return [
    CIPHER_PREFIX,
    iv.toString("base64url"),
    tag.toString("base64url"),
    encrypted.toString("base64url"),
  ].join(":");
}

export function decryptSecret(encoded: string): string {
  const parts = encoded.split(":");
  if (parts.length !== 4 || parts[0] !== CIPHER_PREFIX) {
    throw new Error("密文格式无效");
  }
  const key = resolveEncryptionKey();
  const iv = Buffer.from(parts[1], "base64url");
  const tag = Buffer.from(parts[2], "base64url");
  const ciphertext = Buffer.from(parts[3], "base64url");
  const decipher = crypto.createDecipheriv(CIPHER_ALGO, key, iv);
  decipher.setAuthTag(tag);
  return Buffer.concat([decipher.update(ciphertext), decipher.final()]).toString("utf8");
}

export function sha256Hex(input: string | Buffer): string {
  return crypto.createHash("sha256").update(input).digest("hex");
}

/**
 * 生成易读 6 位数字配对码（供妹妹免输密码一键登录）。
 */
export function generateSixDigitCode(): string {
  const num = crypto.randomInt(100000, 1000000);
  return String(num);
}

/**
 * 生成易读邀请码（去掉容易混淆的 0/O/1/I）。
 */
export function generateInviteCode(prefix = "YRZ"): string {
  const alphabet = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
  let body = "";
  for (let i = 0; i < 8; i++) {
    body += alphabet[crypto.randomInt(0, alphabet.length)];
  }
  return `${prefix}-${body.slice(0, 4)}-${body.slice(4)}`;
}

export function maskSecretPreview(secret: string): string {
  const trimmed = secret.trim();
  if (trimmed.length <= 8) return "••••••••";
  return `${trimmed.slice(0, 4)}••••${trimmed.slice(-4)}`;
}

/**
 * 服务端二次脱敏：清理诊断文本中可能残余的 API Key / Bearer Token / key 参数。
 */
export function sanitizeDiagnosticText(raw: string): string {
  return raw
    .replace(/([?&](?:key|token|api_key|apikey)=)[^&\s]+/gi, "$1***")
    .replace(/(Bearer\s+)[A-Za-z0-9._~+/=-]{8,}/gi, "$1***")
    .replace(/\b(sk-[A-Za-z0-9_-]{12,}|AIza[0-9A-Za-z_-]{20,}|ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,})\b/g, "***");
}
