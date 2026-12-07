import { maybeTriggerBackgroundGithubSync } from "@/lib/github-sync";
import { handleApiRoute, jsonError, jsonOk } from "@/lib/http";
import { getLatestPublishedRelease, getReleaseDeltas } from "@/lib/releases";

export const dynamic = "force-dynamic";

export async function GET(request: Request) {
  return handleApiRoute(async () => {
    maybeTriggerBackgroundGithubSync();
    const { searchParams } = new URL(request.url);
    const channel = searchParams.get("channel")?.trim() || "stable";
    const latest = await getLatestPublishedRelease(channel);
    if (!latest) {
      return jsonError("暂未发布任何版本", 404);
    }
    const origin =
      process.env.NEXT_PUBLIC_APP_URL?.trim().replace(/\/+$/, "") ||
      new URL(request.url).origin;
    const rawDeltas = await getReleaseDeltas(latest.id);

    return jsonOk({
      ...latest,
      downloadUrl: `${origin}${latest.downloadPath}`,
      deltas: rawDeltas.map((d) => ({
        id: d.id,
        fileName: d.fileName,
        sizeBytes: d.sizeBytes,
        sha256: d.sha256,
        downloadUrl: `${origin}${d.downloadPath}`,
      })),
    });
  });
}
