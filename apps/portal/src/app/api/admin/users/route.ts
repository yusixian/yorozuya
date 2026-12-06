import { and, desc, eq } from "drizzle-orm";
import QRCode from "qrcode";
import { z } from "zod";
import { getAdminAiUsageOverview } from "@/lib/ai-usage";
import { auth, getInternalSignupHeaders, requireAdminSession } from "@/lib/auth";
import { generateSixDigitCode, generateUuidV7, sha256Hex } from "@/lib/crypto";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { pairTokens, session, user, userAiAssignments } from "@/lib/db/schema";
import { handleApiRoute, jsonError, jsonOk } from "@/lib/http";
import { getStorageUsageSummary } from "@/lib/storage";

export const dynamic = "force-dynamic";

export async function GET(request: Request) {
  return handleApiRoute(async () => {
    await requireAdminSession(request.headers);
    await ensureDatabaseSchema();

    const { searchParams } = new URL(request.url);
    const daysParam = Number(searchParams.get("usageDays") ?? "30");
    const usageDays = daysParam === 7 || daysParam === 90 ? daysParam : 30;
    const tzParam = searchParams.get("tzOffsetMin");
    const tzOffsetMin = tzParam !== null ? Number(tzParam) : undefined;

    const [usersList, assignments, usageSummary, aiOverview] = await Promise.all([
      db.select().from(user).orderBy(desc(user.createdAt)),
      db.select().from(userAiAssignments).where(eq(userAiAssignments.active, true)),
      getStorageUsageSummary(),
      getAdminAiUsageOverview(usageDays, tzOffsetMin),
    ]);

    const usageMap = new Map(usageSummary.byUser.map((u) => [u.userId, u]));
    const assignMap = new Map<string, Array<{ profileId: string; isDefault: boolean }>>();
    for (const a of assignments) {
      const list = assignMap.get(a.userId) ?? [];
      list.push({ profileId: a.profileId, isDefault: a.isDefault });
      assignMap.set(a.userId, list);
    }

    return jsonOk({
      users: usersList.map((u) => {
        const usage = usageMap.get(u.id);
        const aiUsage = aiOverview.byUser.get(u.id);
        return {
          id: u.id,
          name: u.name,
          email: u.email,
          role: u.role,
          banned: u.banned,
          createdAt: u.createdAt.toISOString(),
          assignments: assignMap.get(u.id) ?? [],
          storageBytes: usage?.totalBytes ?? 0,
          storageObjectCount: usage?.objectCount ?? 0,
          backupCount: usage?.backupCount ?? 0,
          screenshotCount: usage?.screenshotCount ?? 0,
          aiUsage: aiUsage ?? {
            totalTokens: 0,
            inputTokens: 0,
            outputTokens: 0,
            requestCount: 0,
            successCount: 0,
            estimatedCostMicroUsd: 0,
            lastUsedAt: null,
            recentDailyTokens: [0, 0, 0, 0, 0],
          },
        };
      }),
      aiSummary: {
        days: aiOverview.days,
        totalTokens: aiOverview.totalTokens,
        inputTokens: aiOverview.inputTokens,
        outputTokens: aiOverview.outputTokens,
        requestCount: aiOverview.requestCount,
        successCount: aiOverview.successCount,
        activeUserCount: aiOverview.activeUserCount,
        estimatedCostMicroUsd: aiOverview.estimatedCostMicroUsd,
        topProfile: aiOverview.topProfile,
      },
      perUserQuotaMb: usageSummary.perUserQuotaMb,
    });
  });
}

const adminUserActionSchema = z.discriminatedUnion("action", [
  z.object({
    action: z.literal("create"),
    name: z.string().trim().min(1).max(40),
    email: z.string().trim().email(),
    password: z.string().min(6).max(128),
    role: z.enum(["user", "admin"]).optional().default("user"),
  }),
  z.object({
    action: z.literal("toggle_ban"),
    userId: z.string().min(1),
    banned: z.boolean(),
  }),
  z.object({
    action: z.literal("reset_password"),
    userId: z.string().min(1),
    newPassword: z.string().min(6).max(128),
  }),
  z.object({
    action: z.literal("generate_pair_code"),
    userId: z.string().min(1),
    ttlMinutes: z.number().int().min(1).max(1440).optional().default(15),
  }),
  z.object({
    action: z.literal("set_ai_assignments"),
    userId: z.string().min(1),
    profileIds: z.array(z.string().min(1)).max(20),
    defaultProfileId: z.string().nullable().optional(),
  }),
]);

export async function POST(request: Request) {
  return handleApiRoute(async () => {
    const adminCtx = await requireAdminSession(request.headers);
    await ensureDatabaseSchema();
    const body = adminUserActionSchema.parse(await request.json());

    if (body.action === "create") {
      const created = await auth.api.signUpEmail({
        body: {
          name: body.name,
          email: body.email.toLowerCase(),
          password: body.password,
        },
        headers: getInternalSignupHeaders(),
      });
      if (body.role === "admin" && created?.user?.id) {
        await db
          .update(user)
          .set({ role: "admin", updatedAt: new Date() })
          .where(eq(user.id, created.user.id));
      }
      return jsonOk({ user: created.user }, 201);
    }

    if (body.action === "toggle_ban") {
      if (body.userId === adminCtx.user.id && body.banned) {
        return jsonError("不能禁用当前登录的管理员账号", 400);
      }
      await db
        .update(user)
        .set({ banned: body.banned, updatedAt: new Date() })
        .where(eq(user.id, body.userId));
      if (body.banned) {
        await db.delete(session).where(eq(session.userId, body.userId));
      }
      return jsonOk({ ok: true });
    }

    if (body.action === "reset_password") {
      await auth.api.setUserPassword({
        body: {
          userId: body.userId,
          newPassword: body.newPassword,
        },
        headers: request.headers,
      });
      return jsonOk({ ok: true });
    }

    if (body.action === "generate_pair_code") {
      const code = generateSixDigitCode();
      const expiresAt = new Date(Date.now() + body.ttlMinutes * 60 * 1000);
      await db.insert(pairTokens).values({
        id: generateUuidV7(),
        userId: body.userId,
        codeHash: sha256Hex(code),
        expiresAt,
        createdBy: adminCtx.user.id,
      });

      const origin =
        process.env.NEXT_PUBLIC_APP_URL?.trim().replace(/\/+$/, "") ||
        new URL(request.url).origin;
      const pairPayload = `yorozuya://pair?code=${code}&baseUrl=${encodeURIComponent(origin)}`;
      const qrDataUrl = await QRCode.toDataURL(pairPayload, {
        width: 240,
        margin: 1,
        color: { dark: "#141210", light: "#F6F2EA" },
      });

      return jsonOk({
        code,
        pairUri: pairPayload,
        qrDataUrl,
        expiresAt: expiresAt.toISOString(),
      });
    }

    if (body.action === "set_ai_assignments") {
      await db.delete(userAiAssignments).where(eq(userAiAssignments.userId, body.userId));
      const uniqueIds = Array.from(new Set(body.profileIds));
      const effectiveDefault =
        body.defaultProfileId && uniqueIds.includes(body.defaultProfileId)
          ? body.defaultProfileId
          : uniqueIds[0] ?? null;

      if (uniqueIds.length > 0) {
        const now = new Date();
        await db.insert(userAiAssignments).values(
          uniqueIds.map((profileId) => ({
            id: generateUuidV7(),
            userId: body.userId,
            profileId,
            isDefault: profileId === effectiveDefault,
            active: true,
            createdAt: now,
            updatedAt: now,
          })),
        );
      }
      return jsonOk({ ok: true, assignedCount: uniqueIds.length });
    }

    return jsonError("未知操作", 400);
  });
}

export async function DELETE(request: Request) {
  return handleApiRoute(async () => {
    const adminCtx = await requireAdminSession(request.headers);
    await ensureDatabaseSchema();
    const { searchParams } = new URL(request.url);
    const userId = searchParams.get("userId")?.trim();
    if (!userId) return jsonError("缺少 userId", 400);
    if (userId === adminCtx.user.id) return jsonError("不能删除当前管理员自身", 400);

    await db.delete(user).where(and(eq(user.id, userId)));
    return jsonOk({ deleted: true });
  });
}
