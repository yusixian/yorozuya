import { eq } from "drizzle-orm";
import { getSessionFromHeaders, HttpError } from "@/lib/auth";
import { generateUuidV7 } from "@/lib/crypto";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { appReleases } from "@/lib/db/schema";
import { sanitizeFileName } from "@/lib/format";
import { handleApiRoute, jsonError, jsonOk } from "@/lib/http";
import { pruneOldReleases, toPublicReleaseDto } from "@/lib/releases";
import { removeStoredObject, saveStoredObject } from "@/lib/storage";

export const dynamic = "force-dynamic";

async function authorizeReleaseUpload(request: Request): Promise<string | null> {
  const tokenHeader = request.headers.get("x-release-token")?.trim();
  const expectedToken = process.env.RELEASE_UPLOAD_TOKEN?.trim();
  if (tokenHeader && expectedToken && tokenHeader === expectedToken) {
    return null;
  }
  const sessionCtx = await getSessionFromHeaders(request.headers);
  if (!sessionCtx || sessionCtx.user.role !== "admin") {
    throw new HttpError(403, "需要管理员登录态或有效的 X-Release-Token");
  }
  return sessionCtx.user.id;
}

/**
 * 上传并发布 Android APK（支持后台 Web 表单或本地发版脚本 multipart 上传）。
 */
export async function POST(request: Request) {
  return handleApiRoute(async () => {
    await ensureDatabaseSchema();
    const uploaderId = await authorizeReleaseUpload(request);

    const form = await request.formData();
    const file = form.get("file");
    if (!(file instanceof File)) {
      return jsonError("请上传 .apk 安装包文件（字段名 file）", 400);
    }

    const versionName = String(form.get("versionName") || "").trim().replace(/^v/i, "");
    const versionCode = Number.parseInt(String(form.get("versionCode") || ""), 10);
    const channel = String(form.get("channel") || "stable").trim() || "stable";
    const gitSha = String(form.get("gitSha") || "").trim().slice(0, 40);
    const title = String(form.get("title") || `v${versionName}`).trim();
    const changelog = String(form.get("changelog") || "").trim();
    const forceUpdate = String(form.get("forceUpdate") || "false") === "true";
    const published = String(form.get("published") ?? "true") !== "false";

    if (!versionName || !Number.isFinite(versionCode) || versionCode <= 0) {
      return jsonError("versionName 与正整数 versionCode 为必填项", 400);
    }

    const arrayBuffer = await file.arrayBuffer();
    const buffer = Buffer.from(arrayBuffer);
    if (buffer.length === 0) {
      return jsonError("上传文件为空", 400);
    }

    const safeName = sanitizeFileName(
      file.name.endsWith(".apk") ? file.name : `yorozuya-v${versionName}.apk`,
      `yorozuya-v${versionName}.apk`,
    );
    const releaseId = generateUuidV7();
    const storageKey = `releases/v${versionName}-${versionCode}/${safeName}`;

    const stored = await saveStoredObject({
      ownerUserId: uploaderId,
      kind: "apk",
      storageKey,
      fileName: safeName,
      mimeType: "application/vnd.android.package-archive",
      buffer,
      refId: releaseId,
    });

    const existing = await db
      .select()
      .from(appReleases)
      .where(eq(appReleases.versionCode, versionCode))
      .limit(1);

    const now = new Date();
    let row: typeof appReleases.$inferSelect;

    if (existing[0]) {
      const oldStorageObjId = existing[0].storageObjectId;
      const [updated] = await db
        .update(appReleases)
        .set({
          channel,
          versionName,
          gitSha,
          title,
          changelog,
          storageObjectId: stored.id,
          storageProvider: stored.provider,
          storageKey: stored.storageKey,
          fileName: stored.fileName,
          sizeBytes: stored.sizeBytes,
          sha256: stored.sha256,
          apkAvailable: true,
          forceUpdate,
          published,
          publishedAt: now,
          updatedAt: now,
        })
        .where(eq(appReleases.id, existing[0].id))
        .returning();
      if (oldStorageObjId && oldStorageObjId !== stored.id) {
        await removeStoredObject(oldStorageObjId);
      }
      row = updated;
    } else {
      const [inserted] = await db
        .insert(appReleases)
        .values({
          id: releaseId,
          channel,
          versionName,
          versionCode,
          gitSha,
          title,
          changelog,
          storageObjectId: stored.id,
          storageProvider: stored.provider,
          storageKey: stored.storageKey,
          fileName: stored.fileName,
          sizeBytes: stored.sizeBytes,
          sha256: stored.sha256,
          apkAvailable: true,
          forceUpdate,
          published,
          publishedAt: now,
          createdAt: now,
          updatedAt: now,
        })
        .returning();
      row = inserted;
    }

    // 滚动清理超出保留数量的旧版本 APK（默认仅保留最新 3 个，自动删除旧文件释放 R2 空间）
    const pruneResult = await pruneOldReleases(channel);

    return jsonOk(
      {
        release: toPublicReleaseDto(row),
        pruned: pruneResult,
      },
      201,
    );
  });
}
