import QRCode from "qrcode";
import { maybeTriggerBackgroundGithubSync } from "@/lib/github-sync";
import {
  getLatestPublishedRelease,
  listPublishedReleases,
  type PublicReleaseDto,
} from "@/lib/releases";
import { LandingExperience } from "@/components/LandingExperience";

export const dynamic = "force-dynamic";

async function loadLandingData(): Promise<{
  latest: PublicReleaseDto | null;
  totalReleases: number;
  qrDataUrl: string | null;
}> {
  try {
    maybeTriggerBackgroundGithubSync();
    const [latest, all] = await Promise.all([
      getLatestPublishedRelease("stable"),
      listPublishedReleases(100),
    ]);
    if (!latest) return { latest: null, totalReleases: all.length, qrDataUrl: null };
    const baseUrl = (process.env.NEXT_PUBLIC_APP_URL || "").trim().replace(/\/+$/, "");
    const targetUrl = baseUrl ? `${baseUrl}${latest.downloadPath}` : latest.downloadPath;
    const qrDataUrl = baseUrl
      ? await QRCode.toDataURL(targetUrl, {
          width: 220,
          margin: 1,
          color: { dark: "#141210", light: "#F6F2EA" },
        })
      : null;
    return { latest, totalReleases: all.length, qrDataUrl };
  } catch {
    return { latest: null, totalReleases: 0, qrDataUrl: null };
  }
}

export default async function HomePage() {
  const { latest, totalReleases, qrDataUrl } = await loadLandingData();
  return <LandingExperience latest={latest} totalReleases={totalReleases} qrDataUrl={qrDataUrl} />;
}
