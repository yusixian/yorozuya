import { and, eq } from "drizzle-orm";
import { decryptSecret } from "./crypto";
import { db, ensureDatabaseSchema } from "./db";
import { cloudMapProfiles, userMapAssignments } from "./db/schema";

export interface SyncedCloudMapProfileDto {
  cloudProfileId: string;
  name: string;
  providerType: "google_places_new" | "photon_osm";
  fieldTier: "pro" | "enterprise";
  fallbackToOsm: boolean;
  apiKey: string;
  isDefault: boolean;
  configVersion: number;
  updatedAt: string;
}

/**
 * 查询并解密已分配给指定用户的有效云端地图 / Places 配置列表。
 */
export async function getAssignedCloudMapProfiles(userId: string): Promise<SyncedCloudMapProfileDto[]> {
  await ensureDatabaseSchema();
  const rows = await db
    .select({
      assignment: userMapAssignments,
      profile: cloudMapProfiles,
    })
    .from(userMapAssignments)
    .innerJoin(cloudMapProfiles, eq(userMapAssignments.profileId, cloudMapProfiles.id))
    .where(
      and(
        eq(userMapAssignments.userId, userId),
        eq(userMapAssignments.active, true),
        eq(cloudMapProfiles.enabled, true),
      ),
    );

  const results: SyncedCloudMapProfileDto[] = [];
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
      providerType: row.profile.providerType === "photon_osm" ? "photon_osm" : "google_places_new",
      fieldTier: row.profile.fieldTier === "enterprise" ? "enterprise" : "pro",
      fallbackToOsm: row.profile.fallbackToOsm,
      apiKey,
      isDefault: row.assignment.isDefault,
      configVersion: row.profile.configVersion,
      updatedAt: row.profile.updatedAt.toISOString(),
    });
  }
  return results;
}
