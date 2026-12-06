import { maybeTriggerBackgroundGithubSync } from "@/lib/github-sync";
import { listPublishedReleases } from "@/lib/releases";
import { ChangelogViewer } from "@/components/ChangelogViewer";

export const dynamic = "force-dynamic";

export default async function ChangelogPage() {
  maybeTriggerBackgroundGithubSync();
  const releases = await listPublishedReleases(80).catch(() => []);
  return <ChangelogViewer releases={releases} />;
}
