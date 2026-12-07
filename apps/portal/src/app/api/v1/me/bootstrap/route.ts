import { getAssignedCloudAiProfiles } from "@/lib/ai-configs";
import { requireUserSession } from "@/lib/auth";
import { handleApiRoute, jsonOk } from "@/lib/http";
import { getAssignedCloudMapProfiles } from "@/lib/map-configs";
import { getLatestPublishedRelease } from "@/lib/releases";
import { getEffectiveStorageConfig, getUserStorageBytes } from "@/lib/storage";
import { getAssignedCloudWebSearchProfiles } from "@/lib/web-search-configs";

export const dynamic = "force-dynamic";

export async function GET(request: Request) {
  return handleApiRoute(async () => {
    const ctx = await requireUserSession(request.headers);
    const [aiProfiles, mapProfiles, webSearchProfiles, latestRelease, usedBytes, storageCfg] =
      await Promise.all([
        getAssignedCloudAiProfiles(ctx.user.id),
        getAssignedCloudMapProfiles(ctx.user.id),
        getAssignedCloudWebSearchProfiles(ctx.user.id),
        getLatestPublishedRelease("stable"),
        getUserStorageBytes(ctx.user.id),
        getEffectiveStorageConfig(),
      ]);

    return jsonOk({
      user: {
        id: ctx.user.id,
        name: ctx.user.name,
        email: ctx.user.email,
        role: ctx.user.role,
      },
      aiProfiles,
      mapProfiles,
      webSearchProfiles,
      latestRelease,
      storage: {
        usedBytes,
        quotaBytes: storageCfg.perUserQuotaMb * 1024 * 1024,
        cloudBackupAvailable: true,
      },
    });
  });
}
