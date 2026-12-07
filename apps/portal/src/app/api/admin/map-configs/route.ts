import { and, desc, eq, sql } from "drizzle-orm";
import { z } from "zod";
import { requireAdminSession } from "@/lib/auth";
import { encryptSecret, generateUuidV7, maskSecretPreview } from "@/lib/crypto";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { cloudMapProfiles, mapUsageEvents, userMapAssignments } from "@/lib/db/schema";
import { handleApiRoute, jsonError, jsonOk } from "@/lib/http";

export const dynamic = "force-dynamic";

const upsertMapConfigSchema = z.object({
  id: z.string().optional(),
  name: z.string().trim().min(1, "请填写配置名称").max(80),
  providerType: z.enum(["google_places_new", "photon_osm"]).default("google_places_new"),
  fieldTier: z.enum(["pro", "enterprise"]).default("pro"),
  fallbackToOsm: z.boolean().optional().default(true),
  apiKey: z.string().trim().optional(),
  note: z.string().trim().max(300).optional().default(""),
  enabled: z.boolean().optional().default(true),
  assignedUserIds: z.array(z.string()).optional(),
});

export async function GET(request: Request) {
  return handleApiRoute(async () => {
    await requireAdminSession(request.headers);
    await ensureDatabaseSchema();

    const [profiles, assignments, usageCounts] = await Promise.all([
      db.select().from(cloudMapProfiles).orderBy(desc(cloudMapProfiles.updatedAt)),
      db.select().from(userMapAssignments),
      db
        .select({
          cloudProfileId: mapUsageEvents.cloudProfileId,
          skuTier: mapUsageEvents.skuTier,
          count: sql<number>`count(*)::int`,
        })
        .from(mapUsageEvents)
        .groupBy(mapUsageEvents.cloudProfileId, mapUsageEvents.skuTier),
    ]);

    return jsonOk({
      profiles: profiles.map((p) => ({
        id: p.id,
        name: p.name,
        providerType: p.providerType,
        fieldTier: p.fieldTier,
        fallbackToOsm: p.fallbackToOsm,
        apiKeyHint: p.apiKeyHint,
        note: p.note,
        enabled: p.enabled,
        configVersion: p.configVersion,
        updatedAt: p.updatedAt.toISOString(),
        assignedUserIds: assignments
          .filter((a) => a.profileId === p.id && a.active)
          .map((a) => a.userId),
      })),
      usageCounts,
    });
  });
}

export async function POST(request: Request) {
  return handleApiRoute(async () => {
    await requireAdminSession(request.headers);
    await ensureDatabaseSchema();
    const body = upsertMapConfigSchema.parse(await request.json());

    let targetId = body.id;
    let configVersion = 1;

    if (targetId) {
      const existing = await db
        .select()
        .from(cloudMapProfiles)
        .where(eq(cloudMapProfiles.id, targetId))
        .limit(1);
      if (!existing[0]) return jsonError("未找到要更新的地图配置", 404);

      const newApiKey = body.apiKey?.trim();
      const [updated] = await db
        .update(cloudMapProfiles)
        .set({
          name: body.name,
          providerType: body.providerType,
          fieldTier: body.fieldTier,
          fallbackToOsm: body.fallbackToOsm,
          ...(newApiKey
            ? {
                encryptedApiKey: encryptSecret(newApiKey),
                apiKeyHint: maskSecretPreview(newApiKey),
              }
            : {}),
          note: body.note,
          enabled: body.enabled,
          configVersion: sql`${cloudMapProfiles.configVersion} + 1`,
          updatedAt: new Date(),
        })
        .where(eq(cloudMapProfiles.id, targetId))
        .returning();
      configVersion = updated.configVersion;
    } else {
      const rawKey = body.apiKey?.trim() ?? "";
      if (body.providerType === "google_places_new" && !rawKey) {
        return jsonError("新建 Google Places 配置时必须填写 API Key", 400);
      }
      targetId = generateUuidV7();
      const [inserted] = await db
        .insert(cloudMapProfiles)
        .values({
          id: targetId,
          name: body.name,
          providerType: body.providerType,
          fieldTier: body.fieldTier,
          fallbackToOsm: body.fallbackToOsm,
          encryptedApiKey: rawKey ? encryptSecret(rawKey) : encryptSecret("osm_no_key"),
          apiKeyHint: rawKey ? maskSecretPreview(rawKey) : "无密钥 (OSM)",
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
        .from(userMapAssignments)
        .where(eq(userMapAssignments.profileId, targetId));

      for (const a of existingAssignments) {
        const shouldBeActive = desired.has(a.userId);
        if (a.active !== shouldBeActive) {
          await db
            .update(userMapAssignments)
            .set({ active: shouldBeActive, updatedAt: new Date() })
            .where(eq(userMapAssignments.id, a.id));
        }
        desired.delete(a.userId);
      }

      for (const userId of desired) {
        await db
          .insert(userMapAssignments)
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

    await db.delete(cloudMapProfiles).where(and(eq(cloudMapProfiles.id, id)));
    return jsonOk({ deleted: true });
  });
}
