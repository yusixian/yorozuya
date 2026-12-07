import { and, desc, eq, sql } from "drizzle-orm";
import { z } from "zod";
import { requireAdminSession } from "@/lib/auth";
import { encryptSecret, generateUuidV7, maskSecretPreview } from "@/lib/crypto";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { cloudWebSearchProfiles, userWebSearchAssignments } from "@/lib/db/schema";
import { handleApiRoute, jsonError, jsonOk } from "@/lib/http";

export const dynamic = "force-dynamic";

const upsertWebSearchConfigSchema = z.object({
  id: z.string().optional(),
  name: z.string().trim().min(1, "请填写配置名称").max(80),
  providerType: z.enum(["brave"]).default("brave"),
  resultCount: z.number().int().min(1).max(10).default(5),
  apiKey: z.string().trim().optional(),
  note: z.string().trim().max(300).optional().default(""),
  enabled: z.boolean().optional().default(true),
  assignedUserIds: z.array(z.string()).optional(),
});

export async function GET(request: Request) {
  return handleApiRoute(async () => {
    await requireAdminSession(request.headers);
    await ensureDatabaseSchema();

    const [profiles, assignments] = await Promise.all([
      db.select().from(cloudWebSearchProfiles).orderBy(desc(cloudWebSearchProfiles.updatedAt)),
      db.select().from(userWebSearchAssignments),
    ]);

    return jsonOk({
      profiles: profiles.map((p) => ({
        id: p.id,
        name: p.name,
        providerType: p.providerType,
        resultCount: p.resultCount,
        apiKeyHint: p.apiKeyHint,
        note: p.note,
        enabled: p.enabled,
        configVersion: p.configVersion,
        updatedAt: p.updatedAt.toISOString(),
        assignedUserIds: assignments
          .filter((a) => a.profileId === p.id && a.active)
          .map((a) => a.userId),
      })),
    });
  });
}

export async function POST(request: Request) {
  return handleApiRoute(async () => {
    await requireAdminSession(request.headers);
    await ensureDatabaseSchema();
    const body = upsertWebSearchConfigSchema.parse(await request.json());

    let targetId = body.id;
    let configVersion = 1;

    if (targetId) {
      const existing = await db
        .select()
        .from(cloudWebSearchProfiles)
        .where(eq(cloudWebSearchProfiles.id, targetId))
        .limit(1);
      if (!existing[0]) return jsonError("未找到要更新的联网搜索配置", 404);

      const newApiKey = body.apiKey?.trim();
      const [updated] = await db
        .update(cloudWebSearchProfiles)
        .set({
          name: body.name,
          providerType: body.providerType,
          resultCount: body.resultCount,
          ...(newApiKey
            ? {
                encryptedApiKey: encryptSecret(newApiKey),
                apiKeyHint: maskSecretPreview(newApiKey),
              }
            : {}),
          note: body.note,
          enabled: body.enabled,
          configVersion: sql`${cloudWebSearchProfiles.configVersion} + 1`,
          updatedAt: new Date(),
        })
        .where(eq(cloudWebSearchProfiles.id, targetId))
        .returning();
      configVersion = updated.configVersion;
    } else {
      const rawKey = body.apiKey?.trim() ?? "";
      if (!rawKey) {
        return jsonError("新建 Brave 联网搜索配置时必须填写 API Key", 400);
      }
      targetId = generateUuidV7();
      const [inserted] = await db
        .insert(cloudWebSearchProfiles)
        .values({
          id: targetId,
          name: body.name,
          providerType: body.providerType,
          resultCount: body.resultCount,
          encryptedApiKey: encryptSecret(rawKey),
          apiKeyHint: maskSecretPreview(rawKey),
          note: body.note,
          enabled: body.enabled,
        })
        .returning();
      configVersion = inserted.configVersion;
    }

    if (body.assignedUserIds) {
      const desired = new Set(body.assignedUserIds);
      const existingAssignments = await db
        .select()
        .from(userWebSearchAssignments)
        .where(eq(userWebSearchAssignments.profileId, targetId));

      for (const a of existingAssignments) {
        const shouldBeActive = desired.has(a.userId);
        if (a.active !== shouldBeActive) {
          await db
            .update(userWebSearchAssignments)
            .set({ active: shouldBeActive, updatedAt: new Date() })
            .where(eq(userWebSearchAssignments.id, a.id));
        }
        desired.delete(a.userId);
      }

      for (const userId of desired) {
        await db
          .insert(userWebSearchAssignments)
          .values({
            id: generateUuidV7(),
            userId,
            profileId: targetId,
            isDefault: true,
            active: true,
          })
          .onConflictDoNothing();
      }
    }

    return jsonOk({ id: targetId, configVersion });
  });
}

export async function DELETE(request: Request) {
  return handleApiRoute(async () => {
    await requireAdminSession(request.headers);
    await ensureDatabaseSchema();
    const { searchParams } = new URL(request.url);
    const id = searchParams.get("id")?.trim();
    if (!id) return jsonError("缺少 id 参数", 400);

    await db.delete(cloudWebSearchProfiles).where(and(eq(cloudWebSearchProfiles.id, id)));
    return jsonOk({ deleted: true });
  });
}
