import Link from "next/link";
import { ArrowLeft, Archive, Download } from "lucide-react";
import { formatBytes } from "@/lib/format";
import { maybeTriggerBackgroundGithubSync } from "@/lib/github-sync";
import { listPublishedReleases } from "@/lib/releases";

export const dynamic = "force-dynamic";

export default async function ChangelogPage() {
  maybeTriggerBackgroundGithubSync();
  const releases = await listPublishedReleases(60).catch(() => []);

  return (
    <div className="min-h-screen bg-[#141210] text-[#F4EFE6]">
      <div className="mx-auto max-w-3xl px-5 py-12">
        <div className="flex items-center justify-between">
          <Link
            href="/"
            className="inline-flex items-center gap-2 text-xs text-[#9C9387] transition hover:text-[#F4EFE6]"
          >
            <ArrowLeft className="h-3.5 w-3.5" />
            <span>返回万事屋首页</span>
          </Link>
          <Link href="/faq" className="text-xs text-[#D9A773] transition hover:underline">
            常见问题 FAQ →
          </Link>
        </div>

        <h1 className="mt-5 text-2xl font-semibold text-[#F4EFE6]">更新说明与历史版本</h1>
        <p className="mt-1.5 text-sm text-[#9C9387]">
          完整保留历史迭代说明；为节省存储空间，服务器仅滚动保留最新几个版本的 APK 安装包，更早版本已自动归档。
        </p>

        <div className="mt-8 space-y-4">
          {releases.length === 0 ? (
            <div className="rounded-2xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-8 text-center text-sm text-[#9C9387]">
              暂时还没有发布过版本。
            </div>
          ) : (
            releases.map((rel, idx) => (
              <article
                key={rel.id}
                className="rounded-2xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-6"
              >
                <div className="flex flex-wrap items-center justify-between gap-3">
                  <div>
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="text-lg font-semibold text-[#F4EFE6]">
                        v{rel.versionName}
                      </span>
                      <span className="rounded bg-[#28241F] px-2 py-0.5 font-mono text-xs text-[#9C9387]">
                        build {rel.versionCode}
                      </span>
                      {idx === 0 && rel.apkAvailable && (
                        <span className="rounded bg-[#27211B] px-2 py-0.5 text-xs text-[#D9A773]">
                          最新稳定版
                        </span>
                      )}
                      {rel.forceUpdate && rel.apkAvailable && (
                        <span className="rounded bg-[#E05263]/15 px-2 py-0.5 text-xs text-[#E05263]">
                          建议立即升级
                        </span>
                      )}
                      {!rel.apkAvailable && (
                        <span className="inline-flex items-center gap-1 rounded bg-[#28241F] px-2 py-0.5 text-[11px] text-[#9C9387]">
                          <Archive className="h-3 w-3" />
                          安装包已滚动归档
                        </span>
                      )}
                    </div>
                    <div className="mt-1 text-xs text-[#9C9387]">
                      {new Date(rel.publishedAt).toLocaleDateString("zh-CN", {
                        year: "numeric",
                        month: "2-digit",
                        day: "2-digit",
                      })}
                      {rel.apkAvailable && rel.sizeBytes > 0 ? ` · ${formatBytes(rel.sizeBytes)}` : ""}
                      {rel.gitSha ? ` · ${rel.gitSha}` : ""}
                    </div>
                  </div>

                  {rel.apkAvailable ? (
                    <a
                      href={rel.downloadPath}
                      className="inline-flex items-center gap-2 rounded-xl bg-[#EFE9DE] px-4 py-2 text-xs font-semibold text-[#161412] transition hover:bg-[#F7F2EA]"
                    >
                      <Download className="h-3.5 w-3.5" />
                      <span>下载 APK</span>
                    </a>
                  ) : (
                    <span className="rounded-xl border border-[#F4EFE6]/10 px-3 py-1.5 text-xs text-[#9C9387]">
                      仅保留更新说明
                    </span>
                  )}
                </div>

                {rel.title && rel.title !== `v${rel.versionName}` && (
                  <div className="mt-3 text-sm font-medium text-[#D9A773]">{rel.title}</div>
                )}

                {rel.changelog && (
                  <p className="mt-3 whitespace-pre-line text-sm leading-relaxed text-[#D8D1C5]">
                    {rel.changelog}
                  </p>
                )}

                {rel.apkAvailable && rel.sha256 && (
                  <div className="mt-4 break-all rounded-lg bg-[#141210] px-3 py-2 font-mono text-[11px] text-[#9C9387]">
                    SHA-256: {rel.sha256}
                  </div>
                )}
              </article>
            ))
          )}
        </div>
      </div>
    </div>
  );
}
