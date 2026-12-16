import { and, eq } from "drizzle-orm";
import { requireUserSession } from "@/lib/auth";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { syncKeyHandoffs } from "@/lib/db/schema";
import { handleApiRoute, jsonError, jsonOk } from "@/lib/http";

export const dynamic = "force-dynamic";

export async function GET(
  request: Request,
  context: { params: Promise<{ code: string }> },
) {
  return handleApiRoute(async () => {
    const ctx = await requireUserSession(request.headers);
    await ensureDatabaseSchema();

    const { code } = await context.params;
    const normalizedCode = code.trim().toUpperCase();

    const rows = await db
      .select()
      .from(syncKeyHandoffs)
      .where(and(eq(syncKeyHandoffs.code, normalizedCode), eq(syncKeyHandoffs.userId, ctx.user.id)))
      .limit(1);

    const row = rows[0];
    if (!row) {
      return jsonError("配对码无效或已被领取", 404);
    }

    // Always delete immediately (burn-after-read)
    await db
      .delete(syncKeyHandoffs)
      .where(and(eq(syncKeyHandoffs.code, normalizedCode), eq(syncKeyHandoffs.userId, ctx.user.id)));

    if (row.expiresAt.getTime() < Date.now() || row.consumedAt) {
      return jsonError("配对码已过期，请重新发起配对", 410);
    }

    return jsonOk({
      senderPublicKeyX963Base64: row.senderPublicKeyX963Base64,
      ivBase64: row.ivBase64,
      ciphertextBase64: row.ciphertextBase64,
    });
  });
}
