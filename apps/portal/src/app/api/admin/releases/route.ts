import { desc, eq } from "drizzle-orm";
import { z } from "zod";
import { requireAdminSession } from "@/lib/auth";
import { generateUuidV7 } from "@/lib/crypto";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { appReleases } from "@/lib/db/schema";
import { handleApiRoute, jsonError, jsonOk } from "@/lib/http";
import { removeStoredObject } from "@/lib/storage";

export const dynamic = "force-dynamic";

export async function GET(request: Request) {
  return handleApiRoute(async () => {
    await requireAdminSession(request.headers);
    await ensureDatabaseSchema();
    const rows = await db
      .select()
      .from(appReleases)
      .orderBy(desc(appReleases.versionCode))
      .limit(50);

    return jsonOk({
      releases: rows.map((r) => ({
        id: r.id,
        channel: r.channel,
        versionName: r.versionName,
        versionCode: r.versionCode,
        gitSha: r.gitSha,
        title: r.title,
        changelog: r.changelog,
        fileName: r.fileName,
        sizeBytes: Number(r.sizeBytes),
        sha256: r.sha256,
        apkAvailable: r.apkAvailable,
        storageProvider: r.storageProvider,
        forceUpdate: r.forceUpdate,
        published: r.published,
        publishedAt: r.publishedAt.toISOString(),
        downloadPath: `/api/v1/releases/${r.id}/download`,
      })),
    });
  });
}

/**
 * 补录纯文字历史版本更新说明（不占用 APK 存储空间，用于官网 /changelog 完整展示历史迭代）。
 */
export async function POST(request: Request) {
  return handleApiRoute(async () => {
    await requireAdminSession(request.headers);
    await ensureDatabaseSchema();
    const body = z
      .object({
        versionName: z.string().trim().min(1).max(40),
        versionCode: z.number().int().min(1),
        title: z.string().trim().max(120).optional().default(""),
        changelog: z.string().trim().min(1, "请填写更新说明").max(10000),
        publishedAt: z.string().datetime().optional(),
      })
      .parse(await request.json());

    const cleanVersion = body.versionName.replace(/^v/i, "");
    const publishedAt = body.publishedAt ? new Date(body.publishedAt) : new Date();
    const now = new Date();

    const [inserted] = await db
      .insert(appReleases)
      .values({
        id: generateUuidV7(),
        channel: "stable",
        versionName: cleanVersion,
        versionCode: body.versionCode,
        gitSha: "",
        title: body.title || `v${cleanVersion}`,
        changelog: body.changelog,
        storageObjectId: null,
        storageProvider: "archived",
        storageKey: `archived/v${cleanVersion}-${body.versionCode}`,
        fileName: `yorozuya-v${cleanVersion}.apk`,
        sizeBytes: 0,
        sha256: "",
        apkAvailable: false,
        forceUpdate: false,
        published: true,
        publishedAt,
        createdAt: now,
        updatedAt: now,
      })
      .returning();

    return jsonOk({ id: inserted.id }, 201);
  });
}

export async function PATCH(request: Request) {
  return handleApiRoute(async () => {
    await requireAdminSession(request.headers);
    await ensureDatabaseSchema();
    const body = z
      .object({
        id: z.string().min(1),
        published: z.boolean().optional(),
        forceUpdate: z.boolean().optional(),
        title: z.string().trim().max(120).optional(),
        changelog: z.string().max(10000).optional(),
      })
      .parse(await request.json());

    const updated = await db
      .update(appReleases)
      .set({
        ...(body.published !== undefined ? { published: body.published } : {}),
        ...(body.forceUpdate !== undefined ? { forceUpdate: body.forceUpdate } : {}),
        ...(body.title !== undefined ? { title: body.title } : {}),
        ...(body.changelog !== undefined ? { changelog: body.changelog } : {}),
        updatedAt: new Date(),
      })
      .where(eq(appReleases.id, body.id))
      .returning({ id: appReleases.id });

    if (updated.length === 0) return jsonError("未找到该版本", 404);
    return jsonOk({ ok: true });
  });
}

export async function DELETE(request: Request) {
  return handleApiRoute(async () => {
    await requireAdminSession(request.headers);
    await ensureDatabaseSchema();
    const { searchParams } = new URL(request.url);
    const id = searchParams.get("id")?.trim();
    if (!id) return jsonError("缺少 id", 400);

    const rows = await db.select().from(appReleases).where(eq(appReleases.id, id)).limit(1);
    const rel = rows[0];
    if (!rel) return jsonError("未找到该版本", 404);

    if (rel.storageObjectId) {
      await removeStoredObject(rel.storageObjectId);
    }
    await db.delete(appReleases).where(eq(appReleases.id, id));
    return jsonOk({ deleted: true });
  });
}
