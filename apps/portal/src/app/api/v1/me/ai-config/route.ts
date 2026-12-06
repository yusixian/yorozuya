import { getAssignedCloudAiProfiles } from "@/lib/ai-configs";
import { requireUserSession } from "@/lib/auth";
import { handleApiRoute, jsonOk } from "@/lib/http";

export const dynamic = "force-dynamic";

export async function GET(request: Request) {
  return handleApiRoute(async () => {
    const ctx = await requireUserSession(request.headers);
    const profiles = await getAssignedCloudAiProfiles(ctx.user.id);
    return jsonOk({ profiles });
  });
}
