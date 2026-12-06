import { and, eq } from "drizzle-orm";
import { decryptSecret } from "./crypto";
import { db, ensureDatabaseSchema } from "./db";
import { cloudAiProfiles, userAiAssignments, type CloudCapabilitiesJson } from "./db/schema";

export interface SyncedCloudAiProfileDto {
  cloudProfileId: string;
  name: string;
  protocol: "gemini_native" | "openai_compatible";
  baseUrl: string;
  defaultModel: string;
  audioMode: "native_inline" | "openai_input_audio" | "openai_stt_two_stage";
  sttModel: string | null;
  capabilities: CloudCapabilitiesJson;
  extraHeaders: Record<string, string>;
  apiKey: string;
  isDefault: boolean;
  configVersion: number;
  updatedAt: string;
}

/**
 * 查询并解密已分配给指定用户的有效云端 AI 配置列表。
 */
export async function getAssignedCloudAiProfiles(userId: string): Promise<SyncedCloudAiProfileDto[]> {
  await ensureDatabaseSchema();
  const rows = await db
    .select({
      assignment: userAiAssignments,
      profile: cloudAiProfiles,
    })
    .from(userAiAssignments)
    .innerJoin(cloudAiProfiles, eq(userAiAssignments.profileId, cloudAiProfiles.id))
    .where(
      and(
        eq(userAiAssignments.userId, userId),
        eq(userAiAssignments.active, true),
        eq(cloudAiProfiles.enabled, true),
      ),
    );

  const results: SyncedCloudAiProfileDto[] = [];
  for (const row of rows) {
    let apiKey = "";
    try {
      apiKey = decryptSecret(row.profile.encryptedApiKey);
    } catch {
      continue;
    }
    results.push({
      cloudProfileId: row.profile.id,
      name: row.profile.name,
      protocol: row.profile.protocol === "gemini_native" ? "gemini_native" : "openai_compatible",
      baseUrl: row.profile.baseUrl,
      defaultModel: row.profile.defaultModel,
      audioMode:
        row.profile.audioMode === "native_inline" ||
        row.profile.audioMode === "openai_stt_two_stage"
          ? row.profile.audioMode
          : "openai_input_audio",
      sttModel: row.profile.sttModel ?? null,
      capabilities: row.profile.capabilities,
      extraHeaders: row.profile.extraHeaders ?? {},
      apiKey,
      isDefault: row.assignment.isDefault,
      configVersion: row.profile.configVersion,
      updatedAt: row.profile.updatedAt.toISOString(),
    });
  }
  return results;
}
