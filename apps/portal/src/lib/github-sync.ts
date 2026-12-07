import { eq } from "drizzle-orm";
import { decryptSecret, encryptSecret, generateUuidV7, maskSecretPreview } from "./crypto";
import { db, ensureDatabaseSchema } from "./db";
import { appReleaseDeltas, appReleases, githubSyncSettings } from "./db/schema";
import { sanitizeFileName } from "./format";
import { pruneOldReleases, pruneStaleReleaseDeltas } from "./releases";
import { getEffectiveStorageConfig, removeStoredObject, saveStoredObject } from "./storage";

const DEFAULT_ID = "default";

export interface GithubSyncSettingsView {
  enabled: boolean;
  repoSlug: string;
  hasToken: boolean;
  tokenHint: string;
  autoSyncIntervalMin: number;
  lastSyncedAt: string | null;
  lastSyncStatus: string;
  lastSyncMessage: string;
  updatedAt: string | null;
}

export interface GithubSyncSummary {
  ok: boolean;
  fetchedReleases: number;
  downloadedApks: number;
  updatedNotes: number;
  archivedHistory: number;
  prunedApks: number;
  latestVersion: string | null;
  message: string;
}

interface GithubAssetJson {
  name?: string;
  url?: string;
  browser_download_url?: string;
  size?: number;
}

interface GithubReleaseJson {
  id?: number;
  tag_name?: string;
  name?: string;
  body?: string;
  draft?: boolean;
  prerelease?: boolean;
  published_at?: string;
  created_at?: string;
  target_commitish?: string;
  assets?: GithubAssetJson[];
}

const globalSyncState = globalThis as unknown as {
  __yorozuyaGithubSyncPromise?: Promise<GithubSyncSummary> | null;
};

/**
 * 将 semver tag（如 v0.1.38）映射为单调递增的整数 versionCode（10038），
 * 便于在数据库中与手动上传版本并存并按版本高低准确排序。
 */
export function deriveVersionCodeFromTag(tagName: string): number {
  const cleaned = tagName.trim().replace(/^v/i, "").split("-")[0] || "";
  const parts = cleaned.split(".").map((s) => Number.parseInt(s, 10));
  if (parts.length >= 2 && parts.every((n) => Number.isFinite(n) && n >= 0)) {
    const major = parts[0] || 0;
    const minor = parts[1] || 0;
    const patch = parts[2] || 0;
    const derived = major * 1_000_000 + minor * 10_000 + patch;
    if (derived > 0) return derived;
  }
  return Math.floor(Date.now() / 1000);
}

export function cleanVersionName(tagName: string): string {
  return tagName.trim().replace(/^v/i, "");
}

export async function getGithubSyncSettingsView(): Promise<GithubSyncSettingsView> {
  await ensureDatabaseSchema();
  const rows = await db
    .select()
    .from(githubSyncSettings)
    .where(eq(githubSyncSettings.id, DEFAULT_ID))
    .limit(1);
  const row = rows[0];
  if (!row) {
    return {
      enabled: false,
      repoSlug: "",
      hasToken: false,
      tokenHint: "",
      autoSyncIntervalMin: 10,
      lastSyncedAt: null,
      lastSyncStatus: "idle",
      lastSyncMessage: "",
      updatedAt: null,
    };
  }
  return {
    enabled: row.enabled,
    repoSlug: row.repoSlug,
    hasToken: Boolean(row.encryptedToken),
    tokenHint: row.tokenHint,
    autoSyncIntervalMin: row.autoSyncIntervalMin || 10,
    lastSyncedAt: row.lastSyncedAt ? row.lastSyncedAt.toISOString() : null,
    lastSyncStatus: row.lastSyncStatus,
    lastSyncMessage: row.lastSyncMessage,
    updatedAt: row.updatedAt.toISOString(),
  };
}

export async function saveGithubSyncSettings(input: {
  enabled: boolean;
  repoSlug: string;
  token?: string;
  autoSyncIntervalMin?: number;
}): Promise<GithubSyncSettingsView> {
  await ensureDatabaseSchema();
  const existing = await db
    .select()
    .from(githubSyncSettings)
    .where(eq(githubSyncSettings.id, DEFAULT_ID))
    .limit(1);
  const prev = existing[0];

  const cleanSlug = input.repoSlug.trim().replace(/^https?:\/\/github\.com\//i, "").replace(/\.git$/i, "").replace(/^\/+|\/+$/g, "");
  const cleanToken = input.token?.replace(/\s+/g, "").trim() || "";
  const encryptedToken = cleanToken ? encryptSecret(cleanToken) : prev?.encryptedToken || "";
  const tokenHint = cleanToken ? maskSecretPreview(cleanToken) : prev?.tokenHint || "";
  const intervalMin = Math.max(1, Math.min(1440, Math.round(input.autoSyncIntervalMin ?? prev?.autoSyncIntervalMin ?? 10)));
  const now = new Date();

  const values = {
    id: DEFAULT_ID,
    enabled: input.enabled,
    repoSlug: cleanSlug,
    encryptedToken,
    tokenHint,
    autoSyncIntervalMin: intervalMin,
    updatedAt: now,
  };

  if (prev) {
    await db.update(githubSyncSettings).set(values).where(eq(githubSyncSettings.id, DEFAULT_ID));
  } else {
    await db.insert(githubSyncSettings).values(values);
  }
  return getGithubSyncSettingsView();
}

/**
 * 两段式安全下载私有 GitHub Release APK 附件：
 * 1) 携带 Bearer Token 请求 Asset API（redirect: manual）拿到 302 临时签名直链；
 * 2) 剥离 Authorization 头向对象存储直链拉取二进制，避免向 S3 泄露 Token 或触发 400。
 */
async function downloadGithubAssetBuffer(assetUrl: string, token: string): Promise<Buffer> {
  const step1Headers: Record<string, string> = {
    "User-Agent": "Yorozuya-Portal",
    Accept: "application/octet-stream",
    "X-GitHub-Api-Version": "2022-11-28",
  };
  if (token) {
    step1Headers.Authorization = `Bearer ${token}`;
  }

  const step1 = await fetch(assetUrl, {
    method: "GET",
    headers: step1Headers,
    redirect: "manual",
  });

  if (step1.status >= 300 && step1.status < 400) {
    const location = step1.headers.get("location");
    if (!location) {
      throw new Error(`GitHub 资产重定向缺少 Location (HTTP ${step1.status})`);
    }
    const step2 = await fetch(location, {
      method: "GET",
      headers: { "User-Agent": "Yorozuya-Portal" },
    });
    if (!step2.ok) {
      throw new Error(`下载重定向 APK 失败 (HTTP ${step2.status})`);
    }
    return Buffer.from(await step2.arrayBuffer());
  }

  if (!step1.ok) {
    throw new Error(`获取 GitHub Release APK 失败 (HTTP ${step1.status})`);
  }
  return Buffer.from(await step1.arrayBuffer());
}

async function runSyncInternal(): Promise<GithubSyncSummary> {
  await ensureDatabaseSchema();
  const rows = await db
    .select()
    .from(githubSyncSettings)
    .where(eq(githubSyncSettings.id, DEFAULT_ID))
    .limit(1);
  const cfg = rows[0];
  if (!cfg || !cfg.repoSlug) {
    throw new Error("尚未配置 GitHub 仓库（owner/repo）");
  }

  let token = "";
  if (cfg.encryptedToken) {
    token = decryptSecret(cfg.encryptedToken);
  }

  const storageCfg = await getEffectiveStorageConfig();
  const keepCount = Math.max(1, Math.min(20, storageCfg.apkRetentionCount || 3));

  const apiUrl = `https://api.github.com/repos/${cfg.repoSlug}/releases?per_page=30`;
  const headers: Record<string, string> = {
    "User-Agent": "Yorozuya-Portal",
    Accept: "application/vnd.github+json",
    "X-GitHub-Api-Version": "2022-11-28",
  };
  if (token) {
    headers.Authorization = `Bearer ${token}`;
  }

  const res = await fetch(apiUrl, { headers });
  if (!res.ok) {
    const errMsg = `GitHub Releases API 返回 HTTP ${res.status}`;
    await recordSyncResult("error", errMsg);
    throw new Error(errMsg);
  }

  const rawList = (await res.json()) as GithubReleaseJson[];
  const publishedList = rawList.filter((r) => !r.draft && Boolean(r.tag_name));

  // 按推导版本号从新到旧排序，确保最新 N 个带 APK 的版本准确命中
  const sorted = [...publishedList].sort((a, b) => {
    const vcDiff = deriveVersionCodeFromTag(b.tag_name || "") - deriveVersionCodeFromTag(a.tag_name || "");
    if (vcDiff !== 0) return vcDiff;
    return new Date(b.published_at || b.created_at || 0).getTime() - new Date(a.published_at || a.created_at || 0).getTime();
  });

  const existingAll = await db.select().from(appReleases);
  const existingByVersionName = new Map(existingAll.map((r) => [r.versionName.toLowerCase(), r]));
  const existingByVersionCode = new Map(existingAll.map((r) => [r.versionCode, r]));

  let activeApkQuotaUsed = 0;
  let downloadedApks = 0;
  let syncedDeltas = 0;
  let updatedNotes = 0;
  let archivedHistory = 0;
  let latestVersion: string | null = null;
  let latestActiveReleaseId: string | null = null;

  for (const rel of sorted) {
    const tag = String(rel.tag_name || "").trim();
    const versionName = cleanVersionName(tag);
    if (!versionName) continue;
    if (!latestVersion) latestVersion = versionName;

    const title = (rel.name || "").trim() || tag;
    const changelog = (rel.body || "").trim();
    const publishedAt = new Date(rel.published_at || rel.created_at || Date.now());
    const allApks = (rel.assets || []).filter((a) =>
      String(a.name || "").toLowerCase().endsWith(".apk"),
    );
    const apkAsset =
      allApks.find((a) => String(a.name || "").toLowerCase().includes("arm64-v8a")) || allApks[0];
    const deltaAssets = (rel.assets || []).filter((a) =>
      String(a.name || "").toLowerCase().endsWith(".ydp"),
    );

    const existing =
      existingByVersionName.get(versionName.toLowerCase()) ||
      existingByVersionCode.get(deriveVersionCodeFromTag(tag));

    const shouldKeepApk = Boolean(apkAsset) && activeApkQuotaUsed < keepCount;
    if (apkAsset) {
      activeApkQuotaUsed++;
    }
    const isLatestActiveRelease = shouldKeepApk && activeApkQuotaUsed === 1;

    const now = new Date();

    if (shouldKeepApk && apkAsset) {
      const assetDownloadUrl = apkAsset.url || apkAsset.browser_download_url || "";
      const expectedSize = Number(apkAsset.size || 0);
      const alreadySyncedApk =
        existing &&
        existing.apkAvailable &&
        existing.storageObjectId &&
        (expectedSize <= 0 || Number(existing.sizeBytes) === expectedSize);

      if (alreadySyncedApk && existing) {
        // 已有完整 APK：仅同步刷新标题与更新说明，避免重复下载大文件
        if (existing.title !== title || existing.changelog !== changelog) {
          await db
            .update(appReleases)
            .set({ title, changelog, sourceTag: tag, publishedAt, updatedAt: now })
            .where(eq(appReleases.id, existing.id));
          updatedNotes++;
        }
        if (isLatestActiveRelease) {
          latestActiveReleaseId = existing.id;
          syncedDeltas += await syncReleaseDeltas(
            existing.id,
            versionName,
            existing.versionCode,
            deltaAssets,
            token,
          );
        }
        continue;
      }

      // 拉取最新 APK 并转存到 S3/R2（或本地兜底卷）
      const apkBuffer = await downloadGithubAssetBuffer(assetDownloadUrl, token);
      const safeName = sanitizeFileName(apkAsset.name || `yorozuya-v${versionName}.apk`);
      const releaseId = existing?.id || generateUuidV7();
      const versionCode = existing?.versionCode || deriveVersionCodeFromTag(tag);
      const storageKey = `releases/v${versionName}-${versionCode}/${safeName}`;

      const stored = await saveStoredObject({
        ownerUserId: null,
        kind: "apk",
        storageKey,
        fileName: safeName,
        mimeType: "application/vnd.android.package-archive",
        buffer: apkBuffer,
        refId: releaseId,
      });

      if (existing) {
        const oldObjId = existing.storageObjectId;
        await db
          .update(appReleases)
          .set({
            versionName,
            title,
            changelog,
            sourceTag: tag,
            storageObjectId: stored.id,
            storageProvider: stored.provider,
            storageKey: stored.storageKey,
            fileName: stored.fileName,
            sizeBytes: stored.sizeBytes,
            sha256: stored.sha256,
            apkAvailable: true,
            published: true,
            publishedAt,
            updatedAt: now,
          })
          .where(eq(appReleases.id, existing.id));
        if (oldObjId && oldObjId !== stored.id) {
          await removeStoredObject(oldObjId);
        }
      } else {
        await db.insert(appReleases).values({
          id: releaseId,
          channel: "stable",
          versionName,
          versionCode,
          gitSha: "",
          title,
          changelog,
          sourceTag: tag,
          storageObjectId: stored.id,
          storageProvider: stored.provider,
          storageKey: stored.storageKey,
          fileName: stored.fileName,
          sizeBytes: stored.sizeBytes,
          sha256: stored.sha256,
          apkAvailable: true,
          forceUpdate: false,
          published: true,
          publishedAt,
          createdAt: now,
          updatedAt: now,
        });
      }
      downloadedApks++;
      if (isLatestActiveRelease) {
        latestActiveReleaseId = releaseId;
        syncedDeltas += await syncReleaseDeltas(
          releaseId,
          versionName,
          versionCode,
          deltaAssets,
          token,
        );
      }
    } else {
      // 超出滚动保留数的历史版本：仅同步更新说明文字，绝不下载大 APK 占 R2 空间
      if (existing) {
        if (existing.title !== title || existing.changelog !== changelog) {
          await db
            .update(appReleases)
            .set({ title, changelog, sourceTag: tag, publishedAt, updatedAt: now })
            .where(eq(appReleases.id, existing.id));
          updatedNotes++;
        }
      } else {
        const versionCode = deriveVersionCodeFromTag(tag);
        if (existingByVersionCode.has(versionCode)) continue;
        await db.insert(appReleases).values({
          id: generateUuidV7(),
          channel: "stable",
          versionName,
          versionCode,
          gitSha: "",
          title,
          changelog,
          sourceTag: tag,
          storageObjectId: null,
          storageProvider: "archived",
          storageKey: `archived/v${versionName}-${versionCode}`,
          fileName: apkAsset?.name || `yorozuya-v${versionName}.apk`,
          sizeBytes: Number(apkAsset?.size || 0),
          sha256: "",
          apkAvailable: false,
          forceUpdate: false,
          published: true,
          publishedAt,
          createdAt: now,
          updatedAt: now,
        });
        archivedHistory++;
      }
    }
  }

  let prunedStaleDeltas = 0;
  if (latestActiveReleaseId) {
    prunedStaleDeltas = await pruneStaleReleaseDeltas(latestActiveReleaseId);
  }
  const pruneResult = await pruneOldReleases("stable", keepCount);
  const message = `已检查 ${sorted.length} 个 Release：新转存 ${downloadedApks} 个 APK、${syncedDeltas} 个增量补丁，归档 ${archivedHistory} 条历史说明，更新 ${updatedNotes} 条说明，滚动清理 ${pruneResult.prunedCount} 个旧包与 ${prunedStaleDeltas} 个旧补丁`;
  await recordSyncResult("ok", message);

  return {
    ok: true,
    fetchedReleases: sorted.length,
    downloadedApks,
    updatedNotes,
    archivedHistory,
    prunedApks: pruneResult.prunedCount,
    latestVersion,
    message,
  };
}

async function syncReleaseDeltas(
  releaseId: string,
  versionName: string,
  versionCode: number,
  deltaAssets: NonNullable<GithubReleaseJson["assets"]>,
  token: string,
): Promise<number> {
  if (deltaAssets.length === 0) return 0;
  const existingRows = await db
    .select()
    .from(appReleaseDeltas)
    .where(eq(appReleaseDeltas.releaseId, releaseId));
  const existingByName = new Map(existingRows.map((d) => [d.fileName, d]));

  let added = 0;
  for (const asset of deltaAssets) {
    const rawName = String(asset.name || "").trim();
    if (!rawName) continue;
    const safeName = sanitizeFileName(rawName);
    const expectedSize = Number(asset.size || 0);
    const prev = existingByName.get(safeName);
    if (prev && (expectedSize <= 0 || Number(prev.sizeBytes) === expectedSize)) {
      continue;
    }

    const downloadUrl = asset.url || asset.browser_download_url || "";
    if (!downloadUrl) continue;
    const buf = await downloadGithubAssetBuffer(downloadUrl, token);
    const deltaId = generateUuidV7();
    const storageKey = `releases/v${versionName}-${versionCode}/deltas/${safeName}`;
    const stored = await saveStoredObject({
      ownerUserId: null,
      kind: "apk_delta",
      storageKey,
      fileName: safeName,
      mimeType: "application/octet-stream",
      buffer: buf,
      refId: releaseId,
    });

    if (prev) {
      const oldObjId = prev.storageObjectId;
      await db
        .update(appReleaseDeltas)
        .set({
          storageObjectId: stored.id,
          storageProvider: stored.provider,
          storageKey: stored.storageKey,
          sizeBytes: stored.sizeBytes,
          sha256: stored.sha256,
        })
        .where(eq(appReleaseDeltas.id, prev.id));
      if (oldObjId && oldObjId !== stored.id) {
        await removeStoredObject(oldObjId);
      }
    } else {
      await db.insert(appReleaseDeltas).values({
        id: deltaId,
        releaseId,
        storageObjectId: stored.id,
        storageProvider: stored.provider,
        storageKey: stored.storageKey,
        fileName: stored.fileName,
        sizeBytes: stored.sizeBytes,
        sha256: stored.sha256,
      });
    }
    added++;
  }
  return added;
}

async function recordSyncResult(status: "ok" | "error", message: string) {
  const now = new Date();
  await db
    .update(githubSyncSettings)
    .set({
      lastSyncedAt: now,
      lastSyncStatus: status,
      lastSyncMessage: message.slice(0, 500),
      updatedAt: now,
    })
    .where(eq(githubSyncSettings.id, DEFAULT_ID));
}

/**
 * 执行一次带进程内互斥锁的 GitHub Releases 同步（避免并发重复下载同一大 APK）。
 */
export function syncReleasesFromGithub(): Promise<GithubSyncSummary> {
  if (!globalSyncState.__yorozuyaGithubSyncPromise) {
    globalSyncState.__yorozuyaGithubSyncPromise = runSyncInternal().finally(() => {
      globalSyncState.__yorozuyaGithubSyncPromise = null;
    });
  }
  return globalSyncState.__yorozuyaGithubSyncPromise;
}

/**
 * 供首页 / /changelog / /api/v1/releases/latest 调用的非阻塞后台自动同步：
 * 若开启了自动跟随且距离上次同步超过设定冷却间隔，则在后台静默检查拉新，不阻塞当前响应。
 */
export function maybeTriggerBackgroundGithubSync(): void {
  if (globalSyncState.__yorozuyaGithubSyncPromise) return;
  void (async () => {
    try {
      await ensureDatabaseSchema();
      const rows = await db
        .select()
        .from(githubSyncSettings)
        .where(eq(githubSyncSettings.id, DEFAULT_ID))
        .limit(1);
      const cfg = rows[0];
      if (!cfg || !cfg.enabled || !cfg.repoSlug) return;
      const intervalMs = Math.max(1, cfg.autoSyncIntervalMin || 10) * 60 * 1000;
      const lastMs = cfg.lastSyncedAt ? cfg.lastSyncedAt.getTime() : 0;
      if (Date.now() - lastMs < intervalMs) return;
      await syncReleasesFromGithub();
    } catch (err) {
      console.error("[github-background-sync-error]", err);
    }
  })();
}
