import { desc, eq, sql } from "drizzle-orm";
import { z } from "zod";
import { requireAdminSession } from "@/lib/auth";
import { encryptSecret, generateUuidV7, maskSecretPreview } from "@/lib/crypto";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { cloudAiProfiles } from "@/lib/db/schema";
import { handleApiRoute, jsonError, jsonOk } from "@/lib/http";

export const dynamic = "force-dynamic";

const upsertAiConfigSchema = z.object({
  id: z.string().optional(),
  name: z.string().trim().min(1, "请填写配置名称").max(80),
  protocol: z.enum(["gemini_native", "openai_compatible"]),
  baseUrl: z.string().trim().url("请填写有效的 Base URL"),
  defaultModel: z.string().trim().min(1, "请填写默认模型").max(120),
  audioMode: z
    .enum(["native_inline", "openai_input_audio", "openai_stt_two_stage"])
    .optional()
    .default("openai_input_audio"),
  sttModel: z.string().trim().max(120).nullable().optional().default(null),
  capabilities: z
    .object({
      vision: z.boolean(),
      audio: z.boolean(),
      streaming: z.boolean(),
      stt: z.boolean(),
    })
    .optional()
    .default({ vision: true, audio: true, streaming: true, stt: false }),
  extraHeaders: z.record(z.string(), z.string()).optional().default({}),
  apiKey: z.string().trim().optional(),
  note: z.string().trim().max(300).optional().default(""),
  enabled: z.boolean().optional().default(true),
});

export async function GET(request: Request) {
  return handleApiRoute(async () => {
    await requireAdminSession(request.headers);
    await ensureDatabaseSchema();
    const rows = await db.select().from(cloudAiProfiles).orderBy(desc(cloudAiProfiles.updatedAt));
    return jsonOk({
      profiles: rows.map((r) => ({
        id: r.id,
        name: r.name,
        protocol: r.protocol,
        baseUrl: r.baseUrl,
        defaultModel: r.defaultModel,
        audioMode: r.audioMode,
        sttModel: r.sttModel,
        capabilities: r.capabilities,
        extraHeaders: r.extraHeaders,
        apiKeyHint: r.apiKeyHint,
        note: r.note,
        enabled: r.enabled,
        configVersion: r.configVersion,
        updatedAt: r.updatedAt.toISOString(),
      })),
    });
  });
}

export async function POST(request: Request) {
  return handleApiRoute(async () => {
    await requireAdminSession(request.headers);
    await ensureDatabaseSchema();
    const body = upsertAiConfigSchema.parse(await request.json());
    const cleanBaseUrl = body.baseUrl.replace(/\/+$/, "");

    if (body.id) {
      const existing = await db
        .select()
        .from(cloudAiProfiles)
        .where(eq(cloudAiProfiles.id, body.id))
        .limit(1);
      if (!existing[0]) return jsonError("未找到要更新的 AI 配置", 404);

      const newApiKey = body.apiKey?.trim();
      const [updated] = await db
        .update(cloudAiProfiles)
        .set({
          name: body.name,
          protocol: body.protocol,
          baseUrl: cleanBaseUrl,
          defaultModel: body.defaultModel,
          audioMode: body.audioMode,
          sttModel: body.sttModel || null,
          capabilities: body.capabilities,
          extraHeaders: body.extraHeaders,
          ...(newApiKey
            ? {
                encryptedApiKey: encryptSecret(newApiKey),
                apiKeyHint: maskSecretPreview(newApiKey),
              }
            : {}),
          note: body.note,
          enabled: body.enabled,
          configVersion: sql`${cloudAiProfiles.configVersion} + 1`,
          updatedAt: new Date(),
        })
        .where(eq(cloudAiProfiles.id, body.id))
        .returning();

      return jsonOk({ id: updated.id, configVersion: updated.configVersion });
    }

    const rawKey = body.apiKey?.trim();
    if (!rawKey) {
      return jsonError("新建云端 AI 配置时必须填写 API Key", 400);
    }

    const id = generateUuidV7();
    const [inserted] = await db
      .insert(cloudAiProfiles)
      .values({
        id,
        name: body.name,
        protocol: body.protocol,
        baseUrl: cleanBaseUrl,
        defaultModel: body.defaultModel,
        audioMode: body.audioMode,
        sttModel: body.sttModel || null,
        capabilities: body.capabilities,
        extraHeaders: body.extraHeaders,
        encryptedApiKey: encryptSecret(rawKey),
        apiKeyHint: maskSecretPreview(rawKey),
        note: body.note,
        enabled: body.enabled,
      })
      .returning();

    return jsonOk({ id: inserted.id, configVersion: inserted.configVersion }, 201);
  });
}

export async function DELETE(request: Request) {
  return handleApiRoute(async () => {
    await requireAdminSession(request.headers);
    await ensureDatabaseSchema();
    const { searchParams } = new URL(request.url);
    const id = searchParams.get("id")?.trim();
    if (!id) return jsonError("缺少 id", 400);
    await db.delete(cloudAiProfiles).where(eq(cloudAiProfiles.id, id));
    return jsonOk({ deleted: true });
  });
}
