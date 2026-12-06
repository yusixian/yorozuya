import crypto from "node:crypto";
import { and, eq, gt, isNull } from "drizzle-orm";
import { z } from "zod";
import { generateUuidV7, sha256Hex } from "@/lib/crypto";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { pairTokens, session, user } from "@/lib/db/schema";
import { handleApiRoute, jsonError, jsonOk } from "@/lib/http";

const pairExchangeSchema = z.object({
  code: z.string().trim().min(4, "请输入配对码").max(32),
  deviceName: z.string().trim().max(120).optional(),
});

/**
 * 一次性 6 位配对码换取正式 Better Auth Session Bearer Token（给妹妹开箱免输密码用）。
 */
export async function POST(request: Request) {
  return handleApiRoute(async () => {
    await ensureDatabaseSchema();
    const body = pairExchangeSchema.parse(await request.json());
    const cleanCode = body.code.replace(/[^0-9A-Za-z]/g, "").toUpperCase();
    const codeHash = sha256Hex(cleanCode);
    const now = new Date();

    const claimed = await db
      .update(pairTokens)
      .set({ consumedAt: now })
      .where(
        and(
          eq(pairTokens.codeHash, codeHash),
          isNull(pairTokens.consumedAt),
          gt(pairTokens.expiresAt, now),
        ),
      )
      .returning();

    const tokenRow = claimed[0];
    if (!tokenRow) {
      return jsonError("配对码无效、已使用或已过期，请让管理员重新生成", 401);
    }

    const userRows = await db
      .select()
      .from(user)
      .where(eq(user.id, tokenRow.userId))
      .limit(1);
    const targetUser = userRows[0];
    if (!targetUser || targetUser.banned) {
      return jsonError("对应账号不存在或已被停用", 403);
    }

    const sessionId = generateUuidV7();
    const bearerToken = crypto.randomBytes(32).toString("base64url");
    const expiresAt = new Date(Date.now() + 1000 * 60 * 60 * 24 * 30); // 30 天

    await db.insert(session).values({
      id: sessionId,
      token: bearerToken,
      userId: targetUser.id,
      expiresAt,
      userAgent: body.deviceName || request.headers.get("user-agent") || "Yorozuya-Android",
      ipAddress: request.headers.get("x-forwarded-for")?.split(",")[0]?.trim() || null,
      createdAt: now,
      updatedAt: now,
    });

    return jsonOk({
      token: bearerToken,
      expiresAt: expiresAt.toISOString(),
      user: {
        id: targetUser.id,
        email: targetUser.email,
        name: targetUser.name,
        role: targetUser.role,
      },
    });
  });
}
