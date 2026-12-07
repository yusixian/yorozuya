import { z } from "zod";
import { requireUserSession } from "@/lib/auth";
import { generateUuidV7 } from "@/lib/crypto";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { mapUsageEvents } from "@/lib/db/schema";
import { handleApiRoute, jsonOk } from "@/lib/http";

export const dynamic = "force-dynamic";

const reportMapUsageSchema = z.object({
  events: z
    .array(
      z.object({
        cloudProfileId: z.string().max(64).nullable().optional(),
        skuTier: z.enum(["pro", "enterprise", "autocomplete", "osm_fallback"]).default("pro"),
        scene: z.string().max(48).default("other"),
        success: z.boolean().default(true),
        httpStatus: z.number().int().nullable().optional(),
        latencyMs: z.number().int().min(0).max(120000).default(0),
        occurredAt: z.string().optional(),
      }),
    )
    .max(50),
});

export async function POST(request: Request) {
  return handleApiRoute(async () => {
    const ctx = await requireUserSession(request.headers);
    await ensureDatabaseSchema();
    const body = reportMapUsageSchema.parse(await request.json());

    if (body.events.length === 0) {
      return jsonOk({ recorded: 0 });
    }

    const rows = body.events.map((ev) => ({
      id: generateUuidV7(),
      userId: ctx.user.id,
      cloudProfileId: ev.cloudProfileId ?? null,
      skuTier: ev.skuTier,
      scene: ev.scene,
      success: ev.success,
      httpStatus: ev.httpStatus ?? null,
      latencyMs: ev.latencyMs,
      occurredAt: ev.occurredAt ? new Date(ev.occurredAt) : new Date(),
    }));

    await db.insert(mapUsageEvents).values(rows);
    return jsonOk({ recorded: rows.length });
  });
}
