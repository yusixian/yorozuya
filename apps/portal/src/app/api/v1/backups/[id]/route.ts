import { and, eq, isNull } from "drizzle-orm";
import { requireUserSession } from "@/lib/auth";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { userBackups } from "@/lib/db/schema";
import { handleApiRoute, jsonError, jsonOk } from "@/lib/http";
import { removeStoredObject } from "@/lib/storage";

export const dynamic = "force-dynamic";

export async function GET(
  request: Request,
  context: { params: Promise<{ id: string }> },
) {
  return handleApiRoute(async () => {
    const ctx = await requireUserSession(request.headers);
    await ensureDatabaseSchema();
    const { id } = await context.params;
    const rows = await db
      .select()
      .from(userBackups)
      .where(and(eq(userBackups.id, id), eq(userBackups.userId, ctx.user.id), isNull(userBackups.deletedAt)))
      .limit(1);
    const row = rows[0];
    if (!row) return jsonError("未找到该云端备份", 404);
    return jsonOk({
      id: row.id,
      clientRecordId: row.clientRecordId,
      toolType: row.toolType,
      title: row.title,
      summary: row.summary,
      payloadJson: row.payloadJson,
      totalBytes: Number(row.totalBytes),
      updatedAt: row.updatedAt.toISOString(),
    });
  });
}

export async function DELETE(
  request: Request,
  context: { params: Promise<{ id: string }> },
) {
  return handleApiRoute(async () => {
    const ctx = await requireUserSession(request.headers);
    await ensureDatabaseSchema();
    const { id } = await context.params;
    const rows = await db
      .select()
      .from(userBackups)
      .where(and(eq(userBackups.id, id), eq(userBackups.userId, ctx.user.id)))
      .limit(1);
    const row = rows[0];
    if (!row) return jsonError("未找到该云端备份", 404);

    for (const objId of row.attachmentObjectIds || []) {
      await removeStoredObject(objId);
    }
    await db
      .update(userBackups)
      .set({ deletedAt: new Date(), updatedAt: new Date() })
      .where(eq(userBackups.id, id));

    return jsonOk({ deleted: true });
  });
}
