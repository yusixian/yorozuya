import { lt } from "drizzle-orm";
import { z } from "zod";
import { requireUserSession } from "@/lib/auth";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { syncKeyHandoffs } from "@/lib/db/schema";
import { handleApiRoute, jsonOk } from "@/lib/http";

export const dynamic = "force-dynamic";

const handoffSchema = z.object({
  code: z.string().trim().min(6).max(32),
  senderPublicKeyX963Base64: z.string().trim().min(40).max(200),
  ivBase64: z.string().trim().min(8).max(64),
  ciphertextBase64: z.string().trim().min(16).max(4096),
});

export async function POST(request: Request) {
  return handleApiRoute(async () => {
    const ctx = await requireUserSession(request.headers);
    await ensureDatabaseSchema();

    const body = handoffSchema.parse(await request.json());
    const normalizedCode = body.code.toUpperCase();
    const now = new Date();
    const expiresAt = new Date(now.getTime() + 120_000);

    // Opportunistically purge expired handoff rows
    await db.delete(syncKeyHandoffs).where(lt(syncKeyHandoffs.expiresAt, now));

    await db
      .insert(syncKeyHandoffs)
      .values({
        code: normalizedCode,
        userId: ctx.user.id,
        senderPublicKeyX963Base64: body.senderPublicKeyX963Base64,
        ivBase64: body.ivBase64,
        ciphertextBase64: body.ciphertextBase64,
        expiresAt,
      })
      .onConflictDoUpdate({
        target: syncKeyHandoffs.code,
        set: {
          userId: ctx.user.id,
          senderPublicKeyX963Base64: body.senderPublicKeyX963Base64,
          ivBase64: body.ivBase64,
          ciphertextBase64: body.ciphertextBase64,
          expiresAt,
          consumedAt: null,
        },
      });

    return jsonOk({
      code: normalizedCode,
      expiresAt: expiresAt.toISOString(),
    });
  });
}
