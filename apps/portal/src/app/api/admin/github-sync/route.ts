import { z } from "zod";
import { requireAdminSession } from "@/lib/auth";
import {
  getGithubSyncSettingsView,
  saveGithubSyncSettings,
  syncReleasesFromGithub,
} from "@/lib/github-sync";
import { handleApiRoute, jsonOk } from "@/lib/http";

export const dynamic = "force-dynamic";

export async function GET(request: Request) {
  return handleApiRoute(async () => {
    await requireAdminSession(request.headers);
    const settings = await getGithubSyncSettingsView();
    return jsonOk({ settings });
  });
}

const githubSyncPostSchema = z.object({
  action: z.enum(["save", "sync"]).optional().default("save"),
  enabled: z.boolean().optional().default(true),
  repoSlug: z.string().trim().max(200).optional().default(""),
  token: z.string().trim().max(400).optional(),
  autoSyncIntervalMin: z.number().int().min(1).max(1440).optional().default(10),
});

export async function POST(request: Request) {
  return handleApiRoute(async () => {
    await requireAdminSession(request.headers);
    const body = githubSyncPostSchema.parse(await request.json());

    if (body.action === "sync") {
      const summary = await syncReleasesFromGithub();
      const settings = await getGithubSyncSettingsView();
      return jsonOk({ summary, settings });
    }

    const settings = await saveGithubSyncSettings({
      enabled: body.enabled,
      repoSlug: body.repoSlug,
      token: body.token,
      autoSyncIntervalMin: body.autoSyncIntervalMin,
    });
    return jsonOk({ settings });
  });
}
