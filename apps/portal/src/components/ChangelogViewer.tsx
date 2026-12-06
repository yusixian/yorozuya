"use client";

import { useEffect, useMemo, useRef, useState } from "react";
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
import { GITHUB_RELEASES_URL } from "@/lib/links";
import type { PublicReleaseDto } from "@/lib/releases";
import { GithubMark } from "./GithubMark";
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
  const [drawerClosing, setDrawerClosing] = useState(false);
  const [dragY, setDragY] = useState(0);
  const [isDragging, setIsDragging] = useState(false);
  const [copiedId, setCopiedId] = useState<string | null>(null);

  const dragStateRef = useRef<{ pointerId: number; startY: number; startTime: number } | null>(
    null,
  );
  const chipRefs = useRef<Record<string, HTMLButtonElement | null>>({});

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

  // 初始直链 #hash 同步高亮
  useEffect(() => {
    const hash = window.location.hash.replace(/^#/, "");
    if (hash && releases.some((r) => toAnchorId(r) === hash)) {
      setActiveId(hash);
    }
  }, [releases]);

  // 滚动联动高亮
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

  // 移动端顶栏横向胶囊自动将当前版本滚到中间可见
  useEffect(() => {
    if (!activeId) return;
    const chip = chipRefs.current[activeId];
    if (chip && typeof chip.scrollIntoView === "function") {
      chip.scrollIntoView({ behavior: "smooth", inline: "center", block: "nearest" });
    }
  }, [activeId]);

  const closeDrawer = () => {
    setIsDragging(false);
    setDrawerClosing(true);
    setDragY(520);
    window.setTimeout(() => {
      setDrawerOpen(false);
      setDrawerClosing(false);
      setDragY(0);
    }, 180);
  };

  const openDrawer = () => {
    setDragY(0);
    setDrawerClosing(false);
    setDrawerOpen(true);
  };

  // 打开抽屉时锁定背景滚动 + 支持 Esc 关闭
  useEffect(() => {
    if (!drawerOpen) return;
    const prevOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") closeDrawer();
    };
    window.addEventListener("keydown", onKey);
    return () => {
      document.body.style.overflow = prevOverflow;
      window.removeEventListener("keydown", onKey);
    };
  }, [drawerOpen]);

  // 底部抽屉顶部拉杆真实手势拖拽关闭
  const handleSheetPointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    dragStateRef.current = {
      pointerId: e.pointerId,
      startY: e.clientY,
      startTime: performance.now(),
    };
    setIsDragging(true);
    e.currentTarget.setPointerCapture(e.pointerId);
  };

  const handleSheetPointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    const st = dragStateRef.current;
    if (!st || st.pointerId !== e.pointerId) return;
    const delta = e.clientY - st.startY;
    // 向下 1:1 跟随；向上轻微橡皮筋阻尼，手感自然
    if (delta >= 0) {
      setDragY(delta);
    } else {
      setDragY(Math.max(-18, delta * 0.22));
    }
  };

  const finishSheetDrag = (e: React.PointerEvent<HTMLDivElement>) => {
    const st = dragStateRef.current;
    if (!st || st.pointerId !== e.pointerId) return;
    dragStateRef.current = null;
    if (e.currentTarget.hasPointerCapture(e.pointerId)) {
      e.currentTarget.releasePointerCapture(e.pointerId);
    }
    const delta = e.clientY - st.startY;
    const elapsed = Math.max(1, performance.now() - st.startTime);
    const velocity = delta / elapsed; // px/ms

    if (delta > 88 || (delta > 28 && velocity > 0.45)) {
      closeDrawer();
    } else {
      setIsDragging(false);
      setDragY(0);
    }
  };

  const jumpTo = (anchor: string) => {
    setActiveId(anchor);
    if (drawerOpen) {
      setDrawerOpen(false);
      setDrawerClosing(false);
      setDragY(0);
    }
    requestAnimationFrame(() => {
      const el = document.getElementById(anchor);
      if (el) {
        el.scrollIntoView({ behavior: "smooth", block: "start" });
        if (typeof history !== "undefined") {
          history.replaceState(null, "", `#${anchor}`);
        }
      }
    });
  };

  const copyAnchor = (anchor: string) => {
    const url = `${window.location.origin}/changelog#${anchor}`;
    if (navigator.clipboard) {
      navigator.clipboard.writeText(url).catch(() => {});
    }
    setCopiedId(anchor);
    window.setTimeout(() => setCopiedId((prev) => (prev === anchor ? null : prev)), 1600);
  };

  const backdropOpacity = drawerClosing
    ? 0
    : Math.max(0.12, 0.64 * (1 - Math.max(0, dragY) / 360));

  return (
    <div className="min-h-screen">
      <PortalNav
        active="changelog"
        downloadHref={latestDownloadable?.downloadPath ?? null}
        latestVersion={latestDownloadable?.versionName ?? null}
      />

      {/* 手机端吸顶快捷版本条（支持全部版本横向滚动与自动居中追踪） */}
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
            onClick={openDrawer}
            className="inline-flex shrink-0 items-center gap-1.5 rounded-lg border px-2.5 py-1.5 text-xs font-medium transition-transform active:scale-[0.96]"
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
            {filtered.map((rel) => {
              const anchor = toAnchorId(rel);
              const isActive = activeId === anchor;
              return (
                <button
                  key={rel.id}
                  ref={(el) => {
                    chipRefs.current[anchor] = el;
                  }}
                  type="button"
                  onClick={() => jumpTo(anchor)}
                  className="inline-flex shrink-0 items-center gap-1 rounded-full border px-2.5 py-1 font-mono text-[11.5px] transition-[background-color,color,border-color,transform] active:scale-[0.96]"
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
        <div
          className="flex flex-col justify-between gap-4 border-b pb-7 sm:flex-row sm:items-end"
          style={{ borderColor: "var(--line)" }}
        >
          <div>
            <h1
              className="text-2xl font-bold tracking-tight sm:text-4xl"
              style={{ color: "var(--ink)" }}
            >
              更新说明与版本目录
            </h1>
            <p className="mt-2 max-w-2xl text-sm leading-relaxed" style={{ color: "var(--ink-2)" }}>
              共记录 {releases.length} 个版本。服务器滚动保留最新 {downloadableCount || 3} 个版本的 APK 直链安装包，更早版本自动归档为纯说明文档。
            </p>
          </div>
          <a
            href={GITHUB_RELEASES_URL}
            target="_blank"
            rel="noopener noreferrer"
            className="btn-outline-surface inline-flex h-9 shrink-0 items-center gap-1.5 self-start rounded-lg border px-3.5 text-xs font-medium sm:self-end"
          >
            <GithubMark className="h-3.5 w-3.5" />
            <span>GitHub Releases ↗</span>
          </a>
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
                      className="transition-opacity hover:opacity-75"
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
                    className="rounded-lg border py-1 font-medium transition-colors"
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
                    className="rounded-lg border py-1 font-medium transition-colors"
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
                        className="flex w-full items-center justify-between rounded-lg px-2.5 py-2 text-left transition-colors hover:bg-[var(--bg-chip)]"
                        style={{
                          backgroundColor: isActive ? "var(--accent-soft)" : undefined,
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
                const isCopied = copiedId === anchor;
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
                            className="icon-control inline-flex h-6 items-center gap-1 rounded-md border px-1.5 text-[11px]"
                            style={isCopied ? { color: "var(--green)", borderColor: "var(--green)" } : undefined}
                          >
                            {isCopied ? (
                              <>
                                <Check className="h-3 w-3" />
                                <span>已复制</span>
                              </>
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
                          className="mt-1.5 flex flex-wrap items-center gap-x-2 font-mono text-xs tabular-nums"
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
                          className="inline-flex shrink-0 items-center gap-2 rounded-xl px-4 py-2 text-xs font-semibold transition-[opacity,transform] hover:opacity-90 active:scale-[0.96]"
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
                          className="cursor-pointer select-none font-mono text-[11px] transition-colors hover:text-[var(--ink)]"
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

      {/* 手机端可真实下拉关闭的版本目录底部抽屉 */}
      {drawerOpen && (
        <div
          className="fixed inset-0 z-50 flex items-end backdrop-blur-sm transition-[background-color] duration-150 lg:hidden"
          style={{ backgroundColor: `rgba(0, 0, 0, ${backdropOpacity})` }}
          onClick={closeDrawer}
        >
          <div
            role="dialog"
            aria-modal="true"
            aria-label="快速跳转版本目录"
            onClick={(e) => e.stopPropagation()}
            className="flex h-[74vh] max-h-[640px] w-full flex-col rounded-t-3xl border-t px-5 pb-5 pt-2"
            style={{
              backgroundColor: "var(--bg-elev)",
              borderColor: "var(--line-strong)",
              transform: `translate3d(0, ${dragY}px, 0)`,
              transition: isDragging
                ? "none"
                : "transform 220ms cubic-bezier(0.22, 1, 0.36, 1)",
            }}
          >
            {/* 真实可拖拽顶部拉杆区（支持手指下滑关闭 + 回弹） */}
            <div
              onPointerDown={handleSheetPointerDown}
              onPointerMove={handleSheetPointerMove}
              onPointerUp={finishSheetDrag}
              onPointerCancel={finishSheetDrag}
              className="touch-none select-none pb-2 pt-2 cursor-grab active:cursor-grabbing"
              aria-label="向下拖动关闭版本目录"
            >
              <div
                className="mx-auto mb-3 h-1.5 w-11 rounded-full"
                style={{ backgroundColor: "var(--line-strong)" }}
              />
              <div className="flex items-center justify-between">
                <div className="text-sm font-semibold" style={{ color: "var(--ink)" }}>
                  版本目录（{releases.length} 个版本）
                </div>
                <button
                  type="button"
                  onPointerDown={(e) => e.stopPropagation()}
                  onClick={closeDrawer}
                  aria-label="关闭目录"
                  className="icon-control inline-flex h-7 w-7 items-center justify-center rounded-full border border-transparent"
                >
                  <X className="h-4 w-4" />
                </button>
              </div>
            </div>

            <div
              className="mt-2 flex items-center gap-2 rounded-xl border px-3 py-2"
              style={{ backgroundColor: "var(--bg)", borderColor: "var(--line)" }}
            >
              <Search className="h-4 w-4 shrink-0" style={{ color: "var(--ink-3)" }} />
              <input
                type="text"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder="搜版本号（如 0.1.34）或关键词…"
                className="w-full bg-transparent text-base outline-none placeholder:text-[var(--ink-3)]"
                style={{ color: "var(--ink)" }}
              />
              {query && (
                <button
                  type="button"
                  onClick={() => setQuery("")}
                  aria-label="清空搜索"
                  style={{ color: "var(--ink-3)" }}
                >
                  <X className="h-4 w-4" />
                </button>
              )}
            </div>

            <div className="mt-2.5 flex gap-2 text-xs">
              <button
                type="button"
                onClick={() => setOnlyDownloadable(false)}
                className="flex-1 rounded-lg border py-2 font-medium transition-colors"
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
                className="flex-1 rounded-lg border py-2 font-medium transition-colors"
                style={{
                  backgroundColor: onlyDownloadable ? "var(--accent-soft)" : "transparent",
                  borderColor: onlyDownloadable ? "var(--accent-line)" : "var(--line)",
                  color: onlyDownloadable ? "var(--accent)" : "var(--ink-3)",
                }}
              >
                仅看可下载 ({downloadableCount})
              </button>
            </div>

            <div className="mt-3 grid flex-1 content-start grid-cols-2 gap-2 overflow-y-auto overscroll-contain pb-4">
              {filtered.length === 0 ? (
                <div
                  className="col-span-2 py-12 text-center text-xs"
                  style={{ color: "var(--ink-3)" }}
                >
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
                      className="flex flex-col items-start rounded-xl border px-3 py-2.5 text-left transition-transform active:scale-[0.97]"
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
                })
              )}
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
