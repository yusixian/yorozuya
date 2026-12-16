import fs from "node:fs";
import fsp from "node:fs/promises";
import path from "node:path";
import {
  DeleteObjectCommand,
  GetObjectCommand,
  HeadBucketCommand,
  PutObjectCommand,
  S3Client,
} from "@aws-sdk/client-s3";
import { getSignedUrl } from "@aws-sdk/s3-request-presigner";
import { eq, isNull, sql } from "drizzle-orm";
import { decryptSecret, encryptSecret, generateUuidV7, maskSecretPreview, sha256Hex } from "./crypto";
import { db, ensureDatabaseSchema } from "./db";
import { storageObjects, storageSettings, user } from "./db/schema";

export type StorageKind = "apk" | "apk_delta" | "bug_screenshot" | "user_backup" | "sync_blob";

export interface EffectiveS3Config {
  enabled: boolean;
  endpoint: string;
  region: string;
  bucket: string;
  accessKeyId: string;
  secretAccessKey: string;
  publicBaseUrl: string;
  forcePathStyle: boolean;
  perUserQuotaMb: number;
  apkRetentionCount: number;
}

export interface StorageSettingsView {
  enabled: boolean;
  endpoint: string;
  region: string;
  bucket: string;
  accessKeyId: string;
  hasSecretKey: boolean;
  secretKeyHint: string;
  publicBaseUrl: string;
  forcePathStyle: boolean;
  perUserQuotaMb: number;
  apkRetentionCount: number;
  activeDriver: "s3" | "local";
  updatedAt: string | null;
}

const DEFAULT_SETTINGS_ID = "default";
const CACHE_TTL_MS = 15_000;

let cachedConfig: { value: EffectiveS3Config; expiresAt: number } | null = null;

export function invalidateStorageSettingsCache(): void {
  cachedConfig = null;
}

function getLocalStorageRoot(): string {
  return path.resolve(process.env.STORAGE_LOCAL_DIR?.trim() || path.join(process.cwd(), ".data", "storage"));
}

function resolveLocalFilePath(storageKey: string): string {
  const cleanKey = storageKey.replace(/^\/+/, "");
  if (!cleanKey || cleanKey.includes("..") || path.isAbsolute(cleanKey)) {
    throw new Error("非法的存储路径 key");
  }
  const root = getLocalStorageRoot();
  const target = path.resolve(root, cleanKey);
  if (!target.startsWith(root + path.sep) && target !== root) {
    throw new Error("检测到越界存储路径");
  }
  return target;
}

export async function getEffectiveStorageConfig(): Promise<EffectiveS3Config> {
  if (cachedConfig && cachedConfig.expiresAt > Date.now()) {
    return cachedConfig.value;
  }
  await ensureDatabaseSchema();
  const rows = await db
    .select()
    .from(storageSettings)
    .where(eq(storageSettings.id, DEFAULT_SETTINGS_ID))
    .limit(1);

  const row = rows[0];
  let value: EffectiveS3Config;

  if (row) {
    let secret = "";
    if (row.encryptedSecretAccessKey) {
      try {
        secret = decryptSecret(row.encryptedSecretAccessKey);
      } catch {
        secret = "";
      }
    }
    value = {
      enabled:
        row.enabled &&
        Boolean(row.endpoint.trim()) &&
        Boolean(row.bucket.trim()) &&
        Boolean(row.accessKeyId.trim()) &&
        Boolean(secret),
      endpoint: row.endpoint.trim(),
      region: row.region.trim() || "auto",
      bucket: row.bucket.trim(),
      accessKeyId: row.accessKeyId.trim(),
      secretAccessKey: secret,
      publicBaseUrl: row.publicBaseUrl.trim().replace(/\/+$/, ""),
      forcePathStyle: row.forcePathStyle,
      perUserQuotaMb: row.perUserQuotaMb || 200,
      apkRetentionCount: Math.max(1, Math.min(20, row.apkRetentionCount || 3)),
    };
  } else {
    // 兼容可选环境变量兜底（Web GUI 保存后优先用数据库）
    const envEndpoint = process.env.S3_ENDPOINT?.trim() || process.env.R2_ENDPOINT?.trim() || "";
    const envBucket = process.env.S3_BUCKET?.trim() || process.env.R2_BUCKET?.trim() || "";
    const envKeyId = process.env.S3_ACCESS_KEY_ID?.trim() || process.env.R2_ACCESS_KEY_ID?.trim() || "";
    const envSecret =
      process.env.S3_SECRET_ACCESS_KEY?.trim() || process.env.R2_SECRET_ACCESS_KEY?.trim() || "";
    value = {
      enabled: Boolean(envEndpoint && envBucket && envKeyId && envSecret),
      endpoint: envEndpoint,
      region: process.env.S3_REGION?.trim() || "auto",
      bucket: envBucket,
      accessKeyId: envKeyId,
      secretAccessKey: envSecret,
      publicBaseUrl: (process.env.S3_PUBLIC_BASE_URL || process.env.R2_PUBLIC_BASE_URL || "")
        .trim()
        .replace(/\/+$/, ""),
      forcePathStyle: true,
      perUserQuotaMb: 200,
      apkRetentionCount: 3,
    };
  }

  cachedConfig = { value, expiresAt: Date.now() + CACHE_TTL_MS };
  return value;
}

export async function getStorageSettingsView(): Promise<StorageSettingsView> {
  await ensureDatabaseSchema();
  const rows = await db
    .select()
    .from(storageSettings)
    .where(eq(storageSettings.id, DEFAULT_SETTINGS_ID))
    .limit(1);
  const row = rows[0];
  const effective = await getEffectiveStorageConfig();

  if (!row) {
    return {
      enabled: effective.enabled,
      endpoint: effective.endpoint,
      region: effective.region,
      bucket: effective.bucket,
      accessKeyId: effective.accessKeyId,
      hasSecretKey: Boolean(effective.secretAccessKey),
      secretKeyHint: effective.secretAccessKey ? maskSecretPreview(effective.secretAccessKey) : "",
      publicBaseUrl: effective.publicBaseUrl,
      forcePathStyle: effective.forcePathStyle,
      perUserQuotaMb: effective.perUserQuotaMb,
      apkRetentionCount: effective.apkRetentionCount,
      activeDriver: effective.enabled ? "s3" : "local",
      updatedAt: null,
    };
  }

  return {
    enabled: row.enabled,
    endpoint: row.endpoint,
    region: row.region,
    bucket: row.bucket,
    accessKeyId: row.accessKeyId,
    hasSecretKey: Boolean(row.encryptedSecretAccessKey),
    secretKeyHint: row.secretKeyHint,
    publicBaseUrl: row.publicBaseUrl,
    forcePathStyle: row.forcePathStyle,
    perUserQuotaMb: row.perUserQuotaMb,
    apkRetentionCount: row.apkRetentionCount || 3,
    activeDriver: effective.enabled ? "s3" : "local",
    updatedAt: row.updatedAt.toISOString(),
  };
}

export interface SaveStorageSettingsInput {
  enabled: boolean;
  endpoint: string;
  region: string;
  bucket: string;
  accessKeyId: string;
  secretAccessKey?: string;
  publicBaseUrl: string;
  forcePathStyle: boolean;
  perUserQuotaMb: number;
  apkRetentionCount?: number;
}

export async function saveStorageSettings(input: SaveStorageSettingsInput): Promise<StorageSettingsView> {
  await ensureDatabaseSchema();
  const existing = await db
    .select()
    .from(storageSettings)
    .where(eq(storageSettings.id, DEFAULT_SETTINGS_ID))
    .limit(1);

  const prev = existing[0];
  const trimmedSecret = input.secretAccessKey?.trim() || "";
  const encryptedSecret = trimmedSecret
    ? encryptSecret(trimmedSecret)
    : prev?.encryptedSecretAccessKey || "";
  const secretKeyHint = trimmedSecret
    ? maskSecretPreview(trimmedSecret)
    : prev?.secretKeyHint || "";

  const now = new Date();
  const values = {
    id: DEFAULT_SETTINGS_ID,
    enabled: input.enabled,
    endpoint: input.endpoint.trim(),
    region: input.region.trim() || "auto",
    bucket: input.bucket.trim(),
    accessKeyId: input.accessKeyId.trim(),
    encryptedSecretAccessKey: encryptedSecret,
    secretKeyHint,
    publicBaseUrl: input.publicBaseUrl.trim().replace(/\/+$/, ""),
    forcePathStyle: input.forcePathStyle,
    perUserQuotaMb: Math.max(10, Math.min(102400, Math.round(input.perUserQuotaMb || 200))),
    apkRetentionCount: Math.max(1, Math.min(20, Math.round(input.apkRetentionCount || prev?.apkRetentionCount || 3))),
    updatedAt: now,
  };

  if (prev) {
    await db
      .update(storageSettings)
      .set(values)
      .where(eq(storageSettings.id, DEFAULT_SETTINGS_ID));
  } else {
    await db.insert(storageSettings).values(values);
  }

  invalidateStorageSettingsCache();
  return getStorageSettingsView();
}

export function buildS3Client(config: {
  endpoint: string;
  region: string;
  accessKeyId: string;
  secretAccessKey: string;
  forcePathStyle: boolean;
}): S3Client {
  return new S3Client({
    region: config.region || "auto",
    endpoint: config.endpoint,
    forcePathStyle: config.forcePathStyle,
    credentials: {
      accessKeyId: config.accessKeyId,
      secretAccessKey: config.secretAccessKey,
    },
  });
}

export async function testS3Connection(input: {
  endpoint: string;
  region: string;
  bucket: string;
  accessKeyId: string;
  secretAccessKey?: string;
  forcePathStyle: boolean;
}): Promise<{ ok: boolean; latencyMs: number; message: string }> {
  const start = Date.now();
  let secret = input.secretAccessKey?.trim() || "";
  if (!secret) {
    const current = await getEffectiveStorageConfig();
    secret = current.secretAccessKey;
  }
  if (!input.endpoint.trim() || !input.bucket.trim() || !input.accessKeyId.trim() || !secret) {
    return { ok: false, latencyMs: 0, message: "请填写完整的 Endpoint、Bucket、Access Key ID 与 Secret Access Key" };
  }

  try {
    const client = buildS3Client({
      endpoint: input.endpoint.trim(),
      region: input.region.trim() || "auto",
      accessKeyId: input.accessKeyId.trim(),
      secretAccessKey: secret,
      forcePathStyle: input.forcePathStyle,
    });
    await client.send(new HeadBucketCommand({ Bucket: input.bucket.trim() }));
    return {
      ok: true,
      latencyMs: Date.now() - start,
      message: `连接成功（Bucket: ${input.bucket.trim()}）`,
    };
  } catch (err) {
    const msg = err instanceof Error ? err.message : "连接 S3/R2 失败";
    return {
      ok: false,
      latencyMs: Date.now() - start,
      message: msg,
    };
  }
}

export async function saveStoredObject(params: {
  ownerUserId: string | null;
  kind: StorageKind;
  storageKey: string;
  fileName: string;
  mimeType: string;
  buffer: Buffer;
  refId?: string | null;
}) {
  await ensureDatabaseSchema();
  const config = await getEffectiveStorageConfig();
  const sha256 = sha256Hex(params.buffer);
  const id = generateUuidV7();
  let provider: "s3" | "local" = "local";

  if (config.enabled) {
    const client = buildS3Client(config);
    await client.send(
      new PutObjectCommand({
        Bucket: config.bucket,
        Key: params.storageKey,
        Body: params.buffer,
        ContentType: params.mimeType,
        ContentLength: params.buffer.length,
      }),
    );
    provider = "s3";
  } else {
    const localPath = resolveLocalFilePath(params.storageKey);
    await fsp.mkdir(path.dirname(localPath), { recursive: true });
    await fsp.writeFile(localPath, params.buffer);
    provider = "local";
  }

  const [inserted] = await db
    .insert(storageObjects)
    .values({
      id,
      ownerUserId: params.ownerUserId,
      kind: params.kind,
      provider,
      storageKey: params.storageKey,
      fileName: params.fileName,
      mimeType: params.mimeType,
      sizeBytes: params.buffer.length,
      sha256,
      refId: params.refId ?? null,
    })
    .returning();

  return inserted;
}

/**
 * 为客户端直传 S3/R2 签发短效 PUT URL（仅当启用 S3/R2 时可用）。
 */
export async function createPresignedUploadUrl(params: {
  storageKey: string;
  mimeType: string;
  expiresSec?: number;
}): Promise<{ uploadUrl: string; storageKey: string; provider: "s3" } | null> {
  const config = await getEffectiveStorageConfig();
  if (!config.enabled) return null;
  const client = buildS3Client(config);
  const command = new PutObjectCommand({
    Bucket: config.bucket,
    Key: params.storageKey,
    ContentType: params.mimeType,
  });
  const uploadUrl = await getSignedUrl(client, command, { expiresIn: params.expiresSec ?? 600 });
  return { uploadUrl, storageKey: params.storageKey, provider: "s3" };
}

export async function createPresignedDownloadUrl(params: {
  storageKey: string;
  downloadFileName?: string;
  expiresSec?: number;
}): Promise<string | null> {
  const config = await getEffectiveStorageConfig();
  if (!config.enabled) return null;
  const client = buildS3Client(config);
  const command = new GetObjectCommand({
    Bucket: config.bucket,
    Key: params.storageKey,
    ResponseContentDisposition: params.downloadFileName
      ? `attachment; filename="${params.downloadFileName.replace(/"/g, "")}"`
      : undefined,
  });
  return getSignedUrl(client, command, { expiresIn: params.expiresSec ?? 600 });
}

export async function resolvePublicObjectUrl(storageKey: string): Promise<string | null> {
  const config = await getEffectiveStorageConfig();
  if (!config.enabled || !config.publicBaseUrl) return null;
  return `${config.publicBaseUrl}/${storageKey.replace(/^\/+/, "")}`;
}

export async function statLocalObject(storageKey: string): Promise<fs.Stats | null> {
  try {
    const filePath = resolveLocalFilePath(storageKey);
    return await fsp.stat(filePath);
  } catch {
    return null;
  }
}

export function createLocalObjectStream(storageKey: string, start?: number, end?: number): fs.ReadStream {
  const filePath = resolveLocalFilePath(storageKey);
  return fs.createReadStream(filePath, start !== undefined ? { start, end } : undefined);
}

export async function removeStoredObject(objectId: string): Promise<void> {
  await ensureDatabaseSchema();
  const rows = await db.select().from(storageObjects).where(eq(storageObjects.id, objectId)).limit(1);
  const obj = rows[0];
  if (!obj) return;

  if (obj.provider === "s3") {
    const config = await getEffectiveStorageConfig();
    if (config.enabled) {
      const client = buildS3Client(config);
      await client
        .send(new DeleteObjectCommand({ Bucket: config.bucket, Key: obj.storageKey }))
        .catch(() => undefined);
    }
  } else {
    const localPath = resolveLocalFilePath(obj.storageKey);
    await fsp.unlink(localPath).catch(() => undefined);
  }

  await db
    .update(storageObjects)
    .set({ deletedAt: new Date() })
    .where(eq(storageObjects.id, objectId));
}

export interface UserStorageUsageRow {
  userId: string;
  userName: string;
  userEmail: string;
  totalBytes: number;
  objectCount: number;
  backupBytes: number;
  backupCount: number;
  screenshotBytes: number;
  screenshotCount: number;
}

export interface StorageUsageSummary {
  totalBytes: number;
  totalObjects: number;
  apkBytes: number;
  apkCount: number;
  screenshotBytes: number;
  screenshotCount: number;
  backupBytes: number;
  backupCount: number;
  perUserQuotaMb: number;
  byUser: UserStorageUsageRow[];
}

/**
 * 基于数据库记账表快速汇总全桶及每位用户的近似存储占用（无需扫描 S3 全桶）。
 */
export async function getStorageUsageSummary(): Promise<StorageUsageSummary> {
  await ensureDatabaseSchema();
  const config = await getEffectiveStorageConfig();

  const kindRows = await db
    .select({
      kind: storageObjects.kind,
      totalBytes: sql<number>`coalesce(sum(${storageObjects.sizeBytes}), 0)::bigint`,
      objectCount: sql<number>`count(*)::int`,
    })
    .from(storageObjects)
    .where(isNull(storageObjects.deletedAt))
    .groupBy(storageObjects.kind);

  let apkBytes = 0;
  let apkCount = 0;
  let screenshotBytes = 0;
  let screenshotCount = 0;
  let backupBytes = 0;
  let backupCount = 0;

  for (const row of kindRows) {
    const bytes = Number(row.totalBytes || 0);
    const cnt = Number(row.objectCount || 0);
    if (row.kind === "apk") {
      apkBytes = bytes;
      apkCount = cnt;
    } else if (row.kind === "bug_screenshot") {
      screenshotBytes = bytes;
      screenshotCount = cnt;
    } else if (row.kind === "user_backup") {
      backupBytes = bytes;
      backupCount = cnt;
    }
  }

  const userRows = await db
    .select({
      userId: user.id,
      userName: user.name,
      userEmail: user.email,
      totalBytes: sql<number>`coalesce(sum(${storageObjects.sizeBytes}), 0)::bigint`,
      objectCount: sql<number>`count(${storageObjects.id})::int`,
      backupBytes: sql<number>`coalesce(sum(case when ${storageObjects.kind} = 'user_backup' then ${storageObjects.sizeBytes} else 0 end), 0)::bigint`,
      backupCount: sql<number>`coalesce(sum(case when ${storageObjects.kind} = 'user_backup' then 1 else 0 end), 0)::int`,
      screenshotBytes: sql<number>`coalesce(sum(case when ${storageObjects.kind} = 'bug_screenshot' then ${storageObjects.sizeBytes} else 0 end), 0)::bigint`,
      screenshotCount: sql<number>`coalesce(sum(case when ${storageObjects.kind} = 'bug_screenshot' then 1 else 0 end), 0)::int`,
    })
    .from(user)
    .leftJoin(
      storageObjects,
      sql`${storageObjects.ownerUserId} = ${user.id} AND ${storageObjects.deletedAt} IS NULL AND ${storageObjects.kind} != 'apk'`,
    )
    .groupBy(user.id, user.name, user.email);

  const byUser: UserStorageUsageRow[] = userRows
    .map((r) => ({
      userId: r.userId,
      userName: r.userName,
      userEmail: r.userEmail,
      totalBytes: Number(r.totalBytes || 0),
      objectCount: Number(r.objectCount || 0),
      backupBytes: Number(r.backupBytes || 0),
      backupCount: Number(r.backupCount || 0),
      screenshotBytes: Number(r.screenshotBytes || 0),
      screenshotCount: Number(r.screenshotCount || 0),
    }))
    .sort((a, b) => b.totalBytes - a.totalBytes);

  return {
    totalBytes: apkBytes + screenshotBytes + backupBytes,
    totalObjects: apkCount + screenshotCount + backupCount,
    apkBytes,
    apkCount,
    screenshotBytes,
    screenshotCount,
    backupBytes,
    backupCount,
    perUserQuotaMb: config.perUserQuotaMb,
    byUser,
  };
}

export async function getUserStorageBytes(userId: string): Promise<number> {
  await ensureDatabaseSchema();
  const rows = await db
    .select({
      totalBytes: sql<number>`coalesce(sum(${storageObjects.sizeBytes}), 0)::bigint`,
    })
    .from(storageObjects)
    .where(
      sql`${storageObjects.ownerUserId} = ${userId} AND ${storageObjects.deletedAt} IS NULL AND ${storageObjects.kind} != 'apk'`,
    );
  return Number(rows[0]?.totalBytes || 0);
}
