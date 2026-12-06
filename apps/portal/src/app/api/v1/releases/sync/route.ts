import { getSessionFromHeaders, HttpError } from "@/lib/auth";
import { syncReleasesFromGithub } from "@/lib/github-sync";
import { handleApiRoute, jsonOk } from "@/lib/http";

export const dynamic = "force-dynamic";

/**
 * 外部触发 GitHub Release 同步入口（支持 Admin Session 或 X-Release-Token / ?token=，可挂 GitHub Webhook 或 Cron）。
 */
export async function POST(request: Request) {
  return handleApiRoute(async () => {
    const url = new URL(request.url);
    const token =
      request.headers.get("x-release-token")?.trim() ||
      url.searchParams.get("token")?.trim() ||
      "";
    const expected = process.env.RELEASE_UPLOAD_TOKEN?.trim() || "";

    const tokenMatched = Boolean(token && expected && token === expected);
    if (!tokenMatched) {
      const ctx = await getSessionFromHeaders(request.headers);
      if (!ctx || ctx.user.role !== "admin") {
        throw new HttpError(403, "需要管理员登录态或有效的 X-Release-Token");
      }
    }

    const summary = await syncReleasesFromGithub();
    return jsonOk({ summary });
  });
}
