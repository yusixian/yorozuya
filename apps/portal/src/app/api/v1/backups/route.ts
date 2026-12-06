import { and, desc, eq, isNull } from "drizzle-orm";
import { z } from "zod";
import { requireUserSession } from "@/lib/auth";
import { generateUuidV7 } from "@/lib/crypto";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { userBackups } from "@/lib/db/schema";
import { handleApiRoute, jsonError, jsonOk } from "@/lib/http";
import { getEffectiveStorageConfig, getUserStorageBytes, saveStoredObject } from "@/lib/storage";

export const dynamic = "force-dynamic";

const upsertBackupSchema = z.object({
  clientRecordId: z.string().trim().min(1).max(128),
  toolType: z.string().trim().min(1).max(32),
  title: z.string().trim().min(1).max(200),
  summary: z.string().max(1000).optional().default(""),
  payloadJson: z.string().min(2).max(2 * 1024 * 1024), // 单条纯文本/解读备份上限 2MB
});

/**
 * 列出当前用户手动备份到云端的记录（按需云端留存，默认全部保留在手机本地）。
 */
export async function GET(request: Request) {
  return handleApiRoute(async () => {
    const ctx = await requireUserSession(request.headers);
    await ensureDatabaseSchema();
    const [rows, usedBytes, cfg] = await Promise.all([
      db
        .select()
        .from(userBackups)
        .where(and(eq(userBackups.userId, ctx.user.id), isNull(userBackups.deletedAt)))
        .orderBy(desc(userBackups.updatedAt))
        .limit(100),
      getUserStorageBytes(ctx.user.id),
      getEffectiveStorageConfig(),
    ]);

    return jsonOk({
      backups: rows.map((r) => ({
        id: r.id,
        clientRecordId: r.clientRecordId,
        toolType: r.toolType,
        title: r.title,
        summary: r.summary,
        totalBytes: Number(r.totalBytes),
        updatedAt: r.updatedAt.toISOString(),
      })),
      usage: {
        usedBytes,
        quotaBytes: cfg.perUserQuotaMb * 1024 * 1024,
      },
    });
  });
}

/**
 * 按需将单条重要记录手动备份到云端（同时将快照写入 R2/S3 记账表以便管理员按用户统计用量）。
 */
export async function POST(request: Request) {
  return handleApiRoute(async () => {
    const ctx = await requireUserSession(request.headers);
    await ensureDatabaseSchema();
    const body = upsertBackupSchema.parse(await request.json());

    const payloadBuffer = Buffer.from(body.payloadJson, "utf8");
    const [usedBytes, cfg] = await Promise.all([
      getUserStorageBytes(ctx.user.id),
      getEffectiveStorageConfig(),
    ]);
    const quotaBytes = cfg.perUserQuotaMb * 1024 * 1024;
    if (usedBytes + payloadBuffer.length > quotaBytes) {
      return jsonError(
        `云端按需存储空间接近配额上限（${cfg.perUserQuotaMb} MB），请先清理旧备份或联系管理员调大配额`,
        413,
      );
    }

    const existing = await db
      .select()
      .from(userBackups)
      .where(
        and(
          eq(userBackups.userId, ctx.user.id),
          eq(userBackups.clientRecordId, body.clientRecordId),
        ),
      )
      .limit(1);

    const backupId = existing[0]?.id ?? generateUuidV7();
    const storageKey = `user-vault/${ctx.user.id}/${body.clientRecordId}/snapshot-${Date.now()}.json`;

    const storedObj = await saveStoredObject({
      ownerUserId: ctx.user.id,
      kind: "user_backup",
      storageKey,
      fileName: `${body.clientRecordId}.json`,
      mimeType: "application/json",
      buffer: payloadBuffer,
      refId: backupId,
    });

    const now = new Date();
    if (existing[0]) {
      await db
        .update(userBackups)
        .set({
          toolType: body.toolType,
          title: body.title,
          summary: body.summary,
          payloadJson: body.payloadJson,
          attachmentObjectIds: [storedObj.id],
          totalBytes: payloadBuffer.length,
          deletedAt: null,
          updatedAt: now,
        })
        .where(eq(userBackups.id, backupId));
    } else {
      await db.insert(userBackups).values({
        id: backupId,
        userId: ctx.user.id,
        clientRecordId: body.clientRecordId,
        toolType: body.toolType,
        title: body.title,
        summary: body.summary,
        payloadJson: body.payloadJson,
        attachmentObjectIds: [storedObj.id],
        totalBytes: payloadBuffer.length,
        createdAt: now,
        updatedAt: now,
      });
    }

    return jsonOk(
      {
        id: backupId,
        clientRecordId: body.clientRecordId,
        totalBytes: payloadBuffer.length,
        updatedAt: now.toISOString(),
      },
      201,
    );
  });
}
