import { desc, eq } from "drizzle-orm";
import { z } from "zod";
import { requireAdminSession } from "@/lib/auth";
import { generateInviteCode, generateUuidV7 } from "@/lib/crypto";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { inviteCodes } from "@/lib/db/schema";
import { handleApiRoute, jsonError, jsonOk } from "@/lib/http";

export const dynamic = "force-dynamic";

export async function GET(request: Request) {
  return handleApiRoute(async () => {
    await requireAdminSession(request.headers);
    await ensureDatabaseSchema();
    const rows = await db.select().from(inviteCodes).orderBy(desc(inviteCodes.createdAt)).limit(50);
    return jsonOk({
      invites: rows.map((r) => ({
        id: r.id,
        code: r.code,
        label: r.label,
        maxUses: r.maxUses,
        usedCount: r.usedCount,
        active: r.active,
        expiresAt: r.expiresAt ? r.expiresAt.toISOString() : null,
        createdAt: r.createdAt.toISOString(),
      })),
    });
  });
}

const createInviteSchema = z.object({
  label: z.string().trim().max(80).optional().default(""),
  maxUses: z.number().int().min(1).max(100).optional().default(1),
  expiresInDays: z.number().int().min(1).max(365).nullable().optional().default(30),
  customCode: z.string().trim().max(40).optional(),
});

export async function POST(request: Request) {
  return handleApiRoute(async () => {
    const adminCtx = await requireAdminSession(request.headers);
    await ensureDatabaseSchema();
    const body = createInviteSchema.parse(await request.json());

    const code = (body.customCode?.trim() || generateInviteCode()).toUpperCase();
    const expiresAt =
      body.expiresInDays !== null
        ? new Date(Date.now() + body.expiresInDays * 24 * 60 * 60 * 1000)
        : null;

    const [inserted] = await db
      .insert(inviteCodes)
      .values({
        id: generateUuidV7(),
        code,
        label: body.label,
        maxUses: body.maxUses,
        usedCount: 0,
        active: true,
        expiresAt,
        createdBy: adminCtx.user.id,
      })
      .returning();

    return jsonOk(
      {
        invite: {
          id: inserted.id,
          code: inserted.code,
          label: inserted.label,
          maxUses: inserted.maxUses,
          usedCount: inserted.usedCount,
          active: inserted.active,
          expiresAt: inserted.expiresAt ? inserted.expiresAt.toISOString() : null,
          createdAt: inserted.createdAt.toISOString(),
        },
      },
      201,
    );
  });
}

export async function PATCH(request: Request) {
  return handleApiRoute(async () => {
    await requireAdminSession(request.headers);
    await ensureDatabaseSchema();
    const body = z
      .object({
        id: z.string().min(1),
        active: z.boolean(),
      })
      .parse(await request.json());

    const updated = await db
      .update(inviteCodes)
      .set({ active: body.active })
      .where(eq(inviteCodes.id, body.id))
      .returning({ id: inviteCodes.id });

    if (updated.length === 0) return jsonError("未找到邀请码", 404);
    return jsonOk({ ok: true });
  });
}
