import { and, eq } from "drizzle-orm";
import { decryptSecret } from "./crypto";
import { db, ensureDatabaseSchema } from "./db";
import { cloudWebSearchProfiles, userWebSearchAssignments } from "./db/schema";

export interface SyncedCloudWebSearchProfileDto {
  cloudProfileId: string;
  name: string;
  providerType: "brave";
  resultCount: number;
  apiKey: string;
  isDefault: boolean;
  configVersion: number;
  updatedAt: string;
}

/**
 * 查询并解密已分配给指定用户的有效云端联网搜索配置列表。
 */
export async function getAssignedCloudWebSearchProfiles(
  userId: string,
): Promise<SyncedCloudWebSearchProfileDto[]> {
  await ensureDatabaseSchema();
  const rows = await db
    .select({
      assignment: userWebSearchAssignments,
      profile: cloudWebSearchProfiles,
    })
    .from(userWebSearchAssignments)
    .innerJoin(cloudWebSearchProfiles, eq(userWebSearchAssignments.profileId, cloudWebSearchProfiles.id))
    .where(
      and(
        eq(userWebSearchAssignments.userId, userId),
        eq(userWebSearchAssignments.active, true),
        eq(cloudWebSearchProfiles.enabled, true),
      ),
    );

  const results: SyncedCloudWebSearchProfileDto[] = [];
  for (const row of rows) {
    let apiKey = "";
    try {
      apiKey = decryptSecret(row.profile.encryptedApiKey);
    } catch {
      continue;
    }
    if (!apiKey) continue;
    results.push({
      cloudProfileId: row.profile.id,
      name: row.profile.name,
      providerType: "brave",
      resultCount: Math.min(10, Math.max(1, row.profile.resultCount || 5)),
      apiKey,
      isDefault: row.assignment.isDefault,
      configVersion: row.profile.configVersion,
      updatedAt: row.profile.updatedAt.toISOString(),
    });
  }
  return results;
}
