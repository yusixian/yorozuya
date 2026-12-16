import { and, asc, eq, gt } from "drizzle-orm";
import { requireUserSession } from "@/lib/auth";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { encryptedSyncItems } from "@/lib/db/schema";
import { handleApiRoute, jsonError, jsonOk } from "@/lib/http";

export const dynamic = "force-dynamic";

export async function GET(request: Request) {
  return handleApiRoute(async () => {
    const ctx = await requireUserSession(request.headers);
    await ensureDatabaseSchema();

    const url = new URL(request.url);
    const cursorRaw = url.searchParams.get("cursor")?.trim() || "0";
    if (!/^\d+$/.test(cursorRaw)) {
      return jsonError("无效的 cursor 参数", 400);
    }
    const cursor = BigInt(cursorRaw);
    const limitParam = Number(url.searchParams.get("limit") || "200");
    const limit = Math.max(1, Math.min(500, Number.isFinite(limitParam) ? Math.floor(limitParam) : 200));

    const rows = await db
      .select()
      .from(encryptedSyncItems)
      .where(
        and(
          eq(encryptedSyncItems.userId, ctx.user.id),
          gt(encryptedSyncItems.serverSeq, cursor),
        ),
      )
      .orderBy(asc(encryptedSyncItems.serverSeq))
      .limit(limit + 1);

    const hasMore = rows.length > limit;
    const page = hasMore ? rows.slice(0, limit) : rows;
    const nextCursor = page.length > 0 ? page[page.length - 1].serverSeq.toString() : cursorRaw;

    return jsonOk({
      nextCursor,
      hasMore,
      items: page.map((row) => ({
        id: row.entityId,
        entityType: row.entityType,
        keyVersion: row.keyVersion,
        ivBase64: row.ivBase64,
        ciphertextBase64: row.ciphertextBase64,
        ciphertextSha256: row.ciphertextSha256,
        updatedAt: row.updatedAt.toISOString(),
        deletedAt: row.deletedAt ? row.deletedAt.toISOString() : null,
        serverSeq: row.serverSeq.toString(),
      })),
    });
  });
}
