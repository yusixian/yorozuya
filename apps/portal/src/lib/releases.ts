import { and, desc, eq, ne } from "drizzle-orm";
import { db, ensureDatabaseSchema } from "./db";
import { appReleaseDeltas, appReleases } from "./db/schema";
import { getEffectiveStorageConfig, removeStoredObject } from "./storage";

export interface PublicReleaseDeltaDto {
  id: string;
  fileName: string;
  sizeBytes: number;
  sha256: string;
  downloadPath: string;
}

export interface PublicReleaseDto {
  id: string;
  channel: string;
  versionName: string;
  versionCode: number;
  gitSha: string;
  title: string;
  changelog: string;
  fileName: string;
  sizeBytes: number;
  sha256: string;
  apkAvailable: boolean;
  forceUpdate: boolean;
  publishedAt: string;
  downloadPath: string;
}

export function toPublicReleaseDto(row: typeof appReleases.$inferSelect): PublicReleaseDto {
  return {
    id: row.id,
    channel: row.channel,
    versionName: row.versionName,
    versionCode: row.versionCode,
    gitSha: row.gitSha,
    title: row.title || `v${row.versionName}`,
    changelog: row.changelog,
    fileName: row.fileName,
    sizeBytes: Number(row.sizeBytes),
    sha256: row.sha256,
    apkAvailable: row.apkAvailable,
    forceUpdate: row.forceUpdate,
    publishedAt: row.publishedAt.toISOString(),
    downloadPath: `/api/v1/releases/${row.id}/download`,
  };
}

/**
 * 获取最新可下载的稳定版 APK（仅筛选 apkAvailable = true）。
 */
export async function getLatestPublishedRelease(channel = "stable"): Promise<PublicReleaseDto | null> {
  await ensureDatabaseSchema();
  const rows = await db
    .select()
    .from(appReleases)
    .where(
      and(
        eq(appReleases.channel, channel),
        eq(appReleases.published, true),
        eq(appReleases.apkAvailable, true),
      ),
    )
    .orderBy(desc(appReleases.versionCode))
    .limit(1);
  return rows[0] ? toPublicReleaseDto(rows[0]) : null;
}

/**
 * 查询指定版本的全部可用 .ydp 增量补丁列表。
 */
export async function getReleaseDeltas(releaseId: string): Promise<PublicReleaseDeltaDto[]> {
  await ensureDatabaseSchema();
  const rows = await db
    .select()
    .from(appReleaseDeltas)
    .where(eq(appReleaseDeltas.releaseId, releaseId));
  return rows.map((d) => ({
    id: d.id,
    fileName: d.fileName,
    sizeBytes: Number(d.sizeBytes),
    sha256: d.sha256,
    downloadPath: `/api/v1/releases/${releaseId}/download?deltaId=${encodeURIComponent(d.id)}`,
  }));
}

/**
 * 清理非最新版本的历史 .ydp 增量补丁（客户端永远只升往最新版本，旧版补丁无需占存储）。
 */
export async function pruneStaleReleaseDeltas(keepLatestReleaseId: string): Promise<number> {
  await ensureDatabaseSchema();
  const stale = await db
    .select()
    .from(appReleaseDeltas)
    .where(ne(appReleaseDeltas.releaseId, keepLatestReleaseId));

  for (const delta of stale) {
    if (delta.storageObjectId) {
      await removeStoredObject(delta.storageObjectId);
    }
    await db.delete(appReleaseDeltas).where(eq(appReleaseDeltas.id, delta.id));
  }
  return stale.length;
}

/**
 * 列出所有已发布版本的更新说明（含已滚动清理掉大 APK 文件的历史版本文字记录）。
 */
export async function listPublishedReleases(limit = 50): Promise<PublicReleaseDto[]> {
  await ensureDatabaseSchema();
  const rows = await db
    .select()
    .from(appReleases)
    .where(eq(appReleases.published, true))
    .orderBy(desc(appReleases.versionCode))
    .limit(limit);
  return rows.map(toPublicReleaseDto);
}

/**
 * APK 滚动清理：同渠道按 versionCode 倒序仅保留最新 N 个可下载 APK 文件；
 * 超出数量的旧版本会物理删除 S3/R2 或本地卷中的 APK 并释放记账空间，
 * 但保留 app_releases 中的更新说明文本（置 apk_available = false），确保官网 /changelog 历史完整。
 */
export async function pruneOldReleases(
  channel = "stable",
  keepOverride?: number,
): Promise<{ prunedCount: number; prunedVersions: string[] }> {
  await ensureDatabaseSchema();
  const cfg = await getEffectiveStorageConfig();
  const keepCount = Math.max(1, Math.min(20, keepOverride ?? cfg.apkRetentionCount ?? 3));

  const activeApks = await db
    .select()
    .from(appReleases)
    .where(and(eq(appReleases.channel, channel), eq(appReleases.apkAvailable, true)))
    .orderBy(desc(appReleases.versionCode));

  if (activeApks.length <= keepCount) {
    return { prunedCount: 0, prunedVersions: [] };
  }

  const stale = activeApks.slice(keepCount);
  const prunedVersions: string[] = [];

  for (const rel of stale) {
    const deltas = await db
      .select()
      .from(appReleaseDeltas)
      .where(eq(appReleaseDeltas.releaseId, rel.id));
    for (const delta of deltas) {
      if (delta.storageObjectId) {
        await removeStoredObject(delta.storageObjectId);
      }
      await db.delete(appReleaseDeltas).where(eq(appReleaseDeltas.id, delta.id));
    }
    if (rel.storageObjectId) {
      await removeStoredObject(rel.storageObjectId);
    }
    await db
      .update(appReleases)
      .set({
        apkAvailable: false,
        storageObjectId: null,
        updatedAt: new Date(),
      })
      .where(eq(appReleases.id, rel.id));
    prunedVersions.push(`v${rel.versionName} (${rel.versionCode})`);
  }

  return { prunedCount: prunedVersions.length, prunedVersions };
}
