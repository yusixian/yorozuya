import { and, eq, sql } from "drizzle-orm";
import { z } from "zod";
import { auth, ensureBootstrapAdmin, getInternalSignupHeaders } from "@/lib/auth";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { inviteCodes } from "@/lib/db/schema";
import { handleApiRoute, jsonError, jsonOk } from "@/lib/http";

const registerSchema = z.object({
  email: z.string().trim().email("请输入有效的邮箱地址"),
  password: z.string().min(6, "密码至少需要 6 位").max(128),
  name: z.string().trim().min(1, "请输入昵称").max(40),
  inviteCode: z.string().trim().min(4, "请输入邀请码").max(64),
});

export async function POST(request: Request) {
  return handleApiRoute(async () => {
    await ensureDatabaseSchema();
    await ensureBootstrapAdmin();

    const body = registerSchema.parse(await request.json());
    const normalizedCode = body.inviteCode.toUpperCase();

    const codeRows = await db
      .select()
      .from(inviteCodes)
      .where(and(eq(inviteCodes.code, normalizedCode), eq(inviteCodes.active, true)))
      .limit(1);

    const invite = codeRows[0];
    if (!invite) {
      return jsonError("邀请码无效或已停用", 403);
    }
    if (invite.expiresAt && invite.expiresAt.getTime() < Date.now()) {
      return jsonError("邀请码已过期", 403);
    }
    if (invite.usedCount >= invite.maxUses) {
      return jsonError("邀请码已达到使用次数上限", 403);
    }

    // 原子扣减邀请码名额，防止并发复用
    const updated = await db
      .update(inviteCodes)
      .set({ usedCount: sql`${inviteCodes.usedCount} + 1` })
      .where(
        and(
          eq(inviteCodes.id, invite.id),
          eq(inviteCodes.active, true),
          sql`${inviteCodes.usedCount} < ${inviteCodes.maxUses}`,
        ),
      )
      .returning({ id: inviteCodes.id });

    if (updated.length === 0) {
      return jsonError("邀请码名额已用完", 403);
    }

    try {
      const signUpRes = await auth.api.signUpEmail({
        body: {
          email: body.email.toLowerCase(),
          password: body.password,
          name: body.name,
        },
        headers: getInternalSignupHeaders(),
        returnHeaders: true,
      });

      const bearerToken =
        signUpRes.headers?.get("set-auth-token") ||
        (signUpRes.response as { token?: string | null })?.token ||
        null;

      return jsonOk(
        {
          user: {
            id: signUpRes.response.user.id,
            email: signUpRes.response.user.email,
            name: signUpRes.response.user.name,
            role: "user",
          },
          token: bearerToken,
        },
        201,
      );
    } catch (err) {
      // 注册失败时回滚邀请码计数
      await db
        .update(inviteCodes)
        .set({ usedCount: sql`GREATEST(${inviteCodes.usedCount} - 1, 0)` })
        .where(eq(inviteCodes.id, invite.id));
      throw err;
    }
  });
}
