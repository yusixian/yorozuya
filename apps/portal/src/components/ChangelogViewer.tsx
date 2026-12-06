"use client";

import { useEffect, useMemo, useState } from "react";
import ReactMarkdown from "react-markdown";
import remarkGfm from "remark-gfm";
import {
  Archive,
  Check,
  ChevronDown,
  Download,
  Hash,
  List,
  Search,
  X,
} from "lucide-react";
import { formatBytes } from "@/lib/format";
import type { PublicReleaseDto } from "@/lib/releases";
import { PortalNav } from "./PortalNav";

function toAnchorId(rel: PublicReleaseDto): string {
  const safe = rel.versionName.toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "");
  return `v${safe || rel.versionCode}`;
}

function formatDate(iso: string): string {
  return new Date(iso).toLocaleDateString("zh-CN", {
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  });
}

function normalizeChangelogMarkdown(md: string): string {
  // 修复历史 Release 文案中中文粗体闭合前偶发空格（如 `**内容 (PR #46) **`）导致 CommonMark 不解析的问题
  return md.replace(/\*\*([^\n*]*?\S)\s+\*\*/g, "**$1**");
}

interface ChangelogViewerProps {
  releases: PublicReleaseDto[];
}

export function ChangelogViewer({ releases }: ChangelogViewerProps) {
  const [query, setQuery] = useState("");
  const [onlyDownloadable, setOnlyDownloadable] = useState(false);
  const [activeId, setActiveId] = useState<string>(() =>
    releases[0] ? toAnchorId(releases[0]) : "",
  );
  const [drawerOpen, setDrawerOpen] = useState(false);
  const [copiedId, setCopiedId] = useState<string | null>(null);

  const downloadableCount = useMemo(
    () => releases.filter((r) => r.apkAvailable).length,
    [releases],
  );
  const latestDownloadable = useMemo(
    () => releases.find((r) => r.apkAvailable) ?? null,
    [releases],
  );

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase();
    return releases.filter((r) => {
      if (onlyDownloadable && !r.apkAvailable) return false;
      if (!q) return true;
      return (
        r.versionName.toLowerCase().includes(q) ||
        `v${r.versionName}`.toLowerCase().includes(q) ||
        r.title.toLowerCase().includes(q) ||
        r.changelog.toLowerCase().includes(q)
      );
    });
  }, [releases, query, onlyDownloadable]);

  useEffect(() => {
    if (filtered.length === 0) return;
    const elements = filtered
      .map((r) => document.getElementById(toAnchorId(r)))
      .filter((el): el is HTMLElement => Boolean(el));
    if (elements.length === 0) return;

    const observer = new IntersectionObserver(
      (entries) => {
        const visible = entries
          .filter((e) => e.isIntersecting)
          .sort((a, b) => a.boundingClientRect.top - b.boundingClientRect.top);
        if (visible[0]?.target.id) {
          setActiveId(visible[0].target.id);
        }
      },
      { rootMargin: "-120px 0px -65% 0px", threshold: 0.01 },
    );

    elements.forEach((el) => observer.observe(el));
    return () => observer.disconnect();
  }, [filtered]);

  useEffect(() => {
    if (!drawerOpen) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") setDrawerOpen(false);
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [drawerOpen]);

  const jumpTo = (anchor: string) => {
    setActiveId(anchor);
    setDrawerOpen(false);
    const el = document.getElementById(anchor);
    if (el) {
      el.scrollIntoView({ behavior: "smooth", block: "start" });
      if (typeof history !== "undefined") {
        history.replaceState(null, "", `#${anchor}`);
      }
    }
  };

  const copyAnchor = (anchor: string) => {
    const url = `${window.location.origin}/changelog#${anchor}`;
    if (navigator.clipboard) {
      navigator.clipboard.writeText(url).catch(() => {});
    }
    setCopiedId(anchor);
    window.setTimeout(() => setCopiedId((prev) => (prev === anchor ? null : prev)), 1400);
  };

  return (
    <div className="yoru-grid min-h-screen">
      <PortalNav
        active="changelog"
        downloadHref={latestDownloadable?.downloadPath ?? null}
        latestVersion={latestDownloadable?.versionName ?? null}
      />

      {/* 手机端吸顶快捷版本条（1 秒跳转任意版本） */}
      <div
        className="sticky top-16 z-30 border-b backdrop-blur-md lg:hidden"
        style={{
          borderColor: "var(--line)",
          backgroundColor: "color-mix(in srgb, var(--bg) 90%, transparent)",
        }}
      >
        <div className="flex items-center gap-2 px-4 py-2.5">
          <button
            type="button"
            onClick={() => setDrawerOpen(true)}
            className="inline-flex shrink-0 items-center gap-1.5 rounded-lg border px-2.5 py-1.5 text-xs font-medium"
            style={{
              backgroundColor: "var(--bg-elev)",
              borderColor: "var(--accent-line)",
              color: "var(--accent)",
            }}
          >
            <List className="h-3.5 w-3.5" />
            <span>目录 · {releases.length}</span>
            <ChevronDown className="h-3 w-3" />
          </button>

          <div className="flex flex-1 items-center gap-1.5 overflow-x-auto no-scrollbar">
            {filtered.slice(0, 14).map((rel) => {
              const anchor = toAnchorId(rel);
              const isActive = activeId === anchor;
              return (
                <button
                  key={rel.id}
                  type="button"
                  onClick={() => jumpTo(anchor)}
                  className="inline-flex shrink-0 items-center gap-1 rounded-full border px-2.5 py-1 font-mono text-[11.5px] transition"
                  style={{
                    backgroundColor: isActive ? "var(--cta-bg)" : "var(--bg-elev)",
                    borderColor: isActive ? "var(--cta-bg)" : "var(--line)",
                    color: isActive ? "var(--cta-ink)" : "var(--ink-2)",
                    fontWeight: isActive ? 600 : 400,
                  }}
                >
                  {rel.apkAvailable && !isActive && (
                    <span
                      className="h-1.5 w-1.5 rounded-full"
                      style={{ backgroundColor: "var(--green)" }}
                    />
                  )}
                  <span>v{rel.versionName}</span>
                </button>
              );
            })}
          </div>
        </div>
      </div>

      <div className="mx-auto max-w-[1160px] px-4 pb-24 pt-8 sm:px-8 sm:pt-12">
        {/* 页头 */}
        <div className="border-b pb-7" style={{ borderColor: "var(--line)" }}>
          <div className="font-mono text-xs tracking-widest" style={{ color: "var(--accent)" }}>
            RELEASE NOTES · {releases.length} VERSIONS
          </div>
          <h1
            className="mt-2 text-2xl font-bold tracking-tight sm:text-4xl"
            style={{ color: "var(--ink)" }}
          >
            更新说明与版本目录
          </h1>
          <p className="mt-2 max-w-2xl text-sm leading-relaxed" style={{ color: "var(--ink-2)" }}>
            完整保留历次迭代记录。服务器滚动保留最新 {downloadableCount || 3} 个版本的 APK 直链安装包，更早版本自动归档为纯说明文档。
          </p>
        </div>

        {/* 主体双栏：桌面端左侧吸顶目录 + 右侧精排时间线 */}
        <div className="mt-8 grid gap-8 lg:grid-cols-[260px_minmax(0,1fr)] lg:items-start">
          {/* Desktop Sticky Sidebar TOC */}
          <aside className="sticky top-24 hidden lg:block">
            <div
              className="overflow-hidden rounded-2xl border"
              style={{ backgroundColor: "var(--bg-elev)", borderColor: "var(--line)" }}
            >
              <div className="border-b p-3" style={{ borderColor: "var(--line)" }}>
                <div
                  className="flex items-center gap-2 rounded-lg border px-2.5 py-1.5"
                  style={{ backgroundColor: "var(--bg)", borderColor: "var(--line)" }}
                >
                  <Search className="h-3.5 w-3.5 shrink-0" style={{ color: "var(--ink-3)" }} />
                  <input
                    type="text"
                    value={query}
                    onChange={(e) => setQuery(e.target.value)}
                    placeholder="搜索版本或关键词…"
                    className="w-full bg-transparent text-xs outline-none placeholder:text-[var(--ink-3)]"
                    style={{ color: "var(--ink)" }}
                  />
                  {query && (
                    <button
                      type="button"
                      onClick={() => setQuery("")}
                      aria-label="清空搜索"
                      style={{ color: "var(--ink-3)" }}
                    >
                      <X className="h-3.5 w-3.5" />
                    </button>
                  )}
                </div>

                <div className="mt-2.5 grid grid-cols-2 gap-1.5 text-[11.5px]">
                  <button
                    type="button"
                    onClick={() => setOnlyDownloadable(false)}
                    className="rounded-lg border py-1 font-medium transition"
                    style={{
                      backgroundColor: !onlyDownloadable ? "var(--bg-chip)" : "transparent",
                      borderColor: !onlyDownloadable ? "var(--line-strong)" : "var(--line)",
                      color: !onlyDownloadable ? "var(--ink)" : "var(--ink-3)",
                    }}
                  >
                    全部 ({releases.length})
                  </button>
                  <button
                    type="button"
                    onClick={() => setOnlyDownloadable(true)}
                    className="rounded-lg border py-1 font-medium transition"
                    style={{
                      backgroundColor: onlyDownloadable ? "var(--accent-soft)" : "transparent",
                      borderColor: onlyDownloadable ? "var(--accent-line)" : "var(--line)",
                      color: onlyDownloadable ? "var(--accent)" : "var(--ink-3)",
                    }}
                  >
                    可下载 ({downloadableCount})
                  </button>
                </div>
              </div>

              <nav
                aria-label="版本目录"
                className="max-h-[calc(100vh-260px)] space-y-0.5 overflow-y-auto p-2"
              >
                {filtered.length === 0 ? (
                  <div className="px-3 py-6 text-center text-xs" style={{ color: "var(--ink-3)" }}>
                    没有匹配的版本
                  </div>
                ) : (
                  filtered.map((rel) => {
                    const anchor = toAnchorId(rel);
                    const isActive = activeId === anchor;
                    return (
                      <button
                        key={rel.id}
                        type="button"
                        onClick={() => jumpTo(anchor)}
                        className="flex w-full items-center justify-between rounded-lg px-2.5 py-2 text-left transition"
                        style={{
                          backgroundColor: isActive ? "var(--accent-soft)" : "transparent",
                          color: isActive ? "var(--accent)" : "var(--ink-2)",
                        }}
                      >
                        <span className="flex items-center gap-2 font-mono text-xs font-medium">
                          <span
                            className="h-1.5 w-1.5 rounded-full"
                            style={{
                              backgroundColor: rel.apkAvailable
                                ? "var(--green)"
                                : isActive
                                  ? "var(--accent)"
                                  : "var(--line-strong)",
                            }}
                          />
                          <span>v{rel.versionName}</span>
                        </span>
                        <span className="font-mono text-[10.5px]" style={{ color: "var(--ink-3)" }}>
                          {formatDate(rel.publishedAt).slice(5)}
                        </span>
                      </button>
                    );
                  })
                )}
              </nav>
            </div>
          </aside>

          {/* Releases Feed */}
          <div className="min-w-0 space-y-5">
            {filtered.length === 0 ? (
              <div
                className="rounded-2xl border p-10 text-center text-sm"
                style={{
                  backgroundColor: "var(--bg-elev)",
                  borderColor: "var(--line)",
                  color: "var(--ink-3)",
                }}
              >
                {releases.length === 0 ? "暂时还没有发布过版本。" : "未找到匹配的版本，试试其他关键词。"}
              </div>
            ) : (
              filtered.map((rel, idx) => {
                const anchor = toAnchorId(rel);
                const isLatest = idx === 0 && !query && !onlyDownloadable && rel.apkAvailable;
                return (
                  <article
                    key={rel.id}
                    id={anchor}
                    className="scroll-mt-32 rounded-2xl border p-5 transition-colors sm:p-7 lg:scroll-mt-24"
                    style={{
                      backgroundColor: "var(--bg-elev)",
                      borderColor: isLatest ? "var(--accent-line)" : "var(--line)",
                    }}
                  >
                    {/* 版本头 */}
                    <div className="flex flex-wrap items-start justify-between gap-3">
                      <div className="min-w-0">
                        <div className="flex flex-wrap items-center gap-2">
                          <h2
                            className="font-mono text-xl font-bold tracking-tight"
                            style={{ color: "var(--ink)" }}
                          >
                            v{rel.versionName}
                          </h2>

                          <button
                            type="button"
                            onClick={() => copyAnchor(anchor)}
                            title="复制此版本直达链接"
                            aria-label={`复制 v${rel.versionName} 链接`}
                            className="inline-flex h-6 w-6 items-center justify-center rounded-md border transition hover:opacity-100"
                            style={{
                              borderColor: "var(--line)",
                              color: copiedId === anchor ? "var(--green)" : "var(--ink-3)",
                            }}
                          >
                            {copiedId === anchor ? (
                              <Check className="h-3 w-3" />
                            ) : (
                              <Hash className="h-3 w-3" />
                            )}
                          </button>

                          <span
                            className="rounded-md px-2 py-0.5 font-mono text-[11px]"
                            style={{ backgroundColor: "var(--bg-chip)", color: "var(--ink-3)" }}
                          >
                            build {rel.versionCode}
                          </span>

                          {isLatest && (
                            <span
                              className="rounded-md border px-2 py-0.5 text-[11px] font-medium"
                              style={{
                                backgroundColor: "var(--accent-soft)",
                                borderColor: "var(--accent-line)",
                                color: "var(--accent)",
                              }}
                            >
                              最新稳定版
                            </span>
                          )}

                          {rel.forceUpdate && rel.apkAvailable && (
                            <span
                              className="rounded-md px-2 py-0.5 text-[11px] font-medium"
                              style={{
                                backgroundColor: "rgba(224, 82, 99, 0.14)",
                                color: "var(--danger)",
                              }}
                            >
                              建议立即升级
                            </span>
                          )}

                          {!rel.apkAvailable && (
                            <span
                              className="inline-flex items-center gap-1 rounded-md px-2 py-0.5 text-[11px]"
                              style={{ backgroundColor: "var(--bg-chip)", color: "var(--ink-3)" }}
                            >
                              <Archive className="h-3 w-3" />
                              安装包已归档
                            </span>
                          )}
                        </div>

                        <div
                          className="mt-1.5 flex flex-wrap items-center gap-x-2 font-mono text-xs"
                          style={{ color: "var(--ink-3)" }}
                        >
                          <span>{formatDate(rel.publishedAt)}</span>
                          {rel.apkAvailable && rel.sizeBytes > 0 && (
                            <>
                              <span>·</span>
                              <span>{formatBytes(rel.sizeBytes)}</span>
                            </>
                          )}
                          {rel.gitSha && (
                            <>
                              <span>·</span>
                              <span>{rel.gitSha}</span>
                            </>
                          )}
                        </div>
                      </div>

                      {rel.apkAvailable ? (
                        <a
                          href={rel.downloadPath}
                          className="inline-flex shrink-0 items-center gap-2 rounded-xl px-4 py-2 text-xs font-semibold transition hover:opacity-90"
                          style={{ backgroundColor: "var(--cta-bg)", color: "var(--cta-ink)" }}
                        >
                          <Download className="h-3.5 w-3.5" />
                          <span>下载 APK</span>
                        </a>
                      ) : (
                        <span
                          className="shrink-0 rounded-xl border px-3 py-1.5 text-xs"
                          style={{ borderColor: "var(--line)", color: "var(--ink-3)" }}
                        >
                          仅保留说明
                        </span>
                      )}
                    </div>

                    {/* 副标题 */}
                    {rel.title && rel.title !== `v${rel.versionName}` && (
                      <div
                        className="mt-4 text-[15px] font-semibold"
                        style={{ color: "var(--accent)" }}
                      >
                        {rel.title}
                      </div>
                    )}

                    {/* Markdown 精排正文 */}
                    {rel.changelog && (
                      <div
                        className="md-prose mt-4 border-t pt-4"
                        style={{ borderColor: "var(--line)" }}
                      >
                        <ReactMarkdown
                          remarkPlugins={[remarkGfm]}
                          components={{
                            a: ({ node: _node, ...props }) => (
                              <a {...props} target="_blank" rel="noreferrer noopener" />
                            ),
                          }}
                        >
                          {normalizeChangelogMarkdown(rel.changelog)}
                        </ReactMarkdown>
                      </div>
                    )}

                    {/* SHA-256 校验（默认折叠保持整洁） */}
                    {rel.apkAvailable && rel.sha256 && (
                      <details className="mt-4">
                        <summary
                          className="cursor-pointer select-none font-mono text-[11px]"
                          style={{ color: "var(--ink-3)" }}
                        >
                          校验信息 (SHA-256)
                        </summary>
                        <div
                          className="mt-2 break-all rounded-lg border px-3 py-2 font-mono text-[11px]"
                          style={{
                            backgroundColor: "var(--bg)",
                            borderColor: "var(--line)",
                            color: "var(--ink-3)",
                          }}
                        >
                          {rel.sha256}
                        </div>
                      </details>
                    )}
                  </article>
                );
              })
            )}
          </div>
        </div>
      </div>

      {/* 手机端版本目录底部抽屉 */}
      {drawerOpen && (
        <div
          className="fixed inset-0 z-50 flex items-end bg-black/65 backdrop-blur-sm lg:hidden"
          onClick={() => setDrawerOpen(false)}
        >
          <div
            role="dialog"
            aria-modal="true"
            aria-label="快速跳转版本目录"
            onClick={(e) => e.stopPropagation()}
            className="flex max-h-[78vh] w-full flex-col rounded-t-3xl border-t p-5"
            style={{ backgroundColor: "var(--bg-elev)", borderColor: "var(--line-strong)" }}
          >
            <div className="mx-auto mb-3 h-1 w-10 rounded-full" style={{ backgroundColor: "var(--line-strong)" }} />

            <div className="flex items-center justify-between">
              <div className="text-sm font-semibold" style={{ color: "var(--ink)" }}>
                版本目录（{releases.length} 个版本）
              </div>
              <button
                type="button"
                onClick={() => setDrawerOpen(false)}
                aria-label="关闭目录"
                className="rounded-full p-1"
                style={{ color: "var(--ink-3)" }}
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            <div
              className="mt-3 flex items-center gap-2 rounded-xl border px-3 py-2"
              style={{ backgroundColor: "var(--bg)", borderColor: "var(--line)" }}
            >
              <Search className="h-4 w-4 shrink-0" style={{ color: "var(--ink-3)" }} />
              <input
                type="text"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder="搜版本号（如 0.1.34）或关键词…"
                className="w-full bg-transparent text-sm outline-none placeholder:text-[var(--ink-3)]"
                style={{ color: "var(--ink)" }}
              />
              {query && (
                <button type="button" onClick={() => setQuery("")} style={{ color: "var(--ink-3)" }}>
                  <X className="h-4 w-4" />
                </button>
              )}
            </div>

            <div className="mt-2.5 flex gap-2 text-xs">
              <button
                type="button"
                onClick={() => setOnlyDownloadable(false)}
                className="flex-1 rounded-lg border py-1.5 font-medium"
                style={{
                  backgroundColor: !onlyDownloadable ? "var(--bg-chip)" : "transparent",
                  borderColor: !onlyDownloadable ? "var(--line-strong)" : "var(--line)",
                  color: !onlyDownloadable ? "var(--ink)" : "var(--ink-3)",
                }}
              >
                全部 ({releases.length})
              </button>
              <button
                type="button"
                onClick={() => setOnlyDownloadable(true)}
                className="flex-1 rounded-lg border py-1.5 font-medium"
                style={{
                  backgroundColor: onlyDownloadable ? "var(--accent-soft)" : "transparent",
                  borderColor: onlyDownloadable ? "var(--accent-line)" : "var(--line)",
                  color: onlyDownloadable ? "var(--accent)" : "var(--ink-3)",
                }}
              >
                仅看可下载 ({downloadableCount})
              </button>
            </div>

            <div className="mt-3 grid flex-1 grid-cols-2 gap-2 overflow-y-auto pb-4">
              {filtered.map((rel) => {
                const anchor = toAnchorId(rel);
                const isActive = activeId === anchor;
                return (
                  <button
                    key={rel.id}
                    type="button"
                    onClick={() => jumpTo(anchor)}
                    className="flex flex-col items-start rounded-xl border px-3 py-2.5 text-left transition"
                    style={{
                      backgroundColor: isActive ? "var(--accent-soft)" : "var(--bg)",
                      borderColor: isActive ? "var(--accent-line)" : "var(--line)",
                    }}
                  >
                    <div className="flex w-full items-center justify-between font-mono text-xs font-semibold">
                      <span style={{ color: isActive ? "var(--accent)" : "var(--ink)" }}>
                        v{rel.versionName}
                      </span>
                      {rel.apkAvailable && (
                        <span
                          className="h-1.5 w-1.5 rounded-full"
                          style={{ backgroundColor: "var(--green)" }}
                        />
                      )}
                    </div>
                    <span className="mt-1 font-mono text-[10.5px]" style={{ color: "var(--ink-3)" }}>
                      {formatDate(rel.publishedAt)}
                    </span>
                  </button>
                );
              })}
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
