"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import Link from "next/link";
import { Download, Maximize2, Pause, Play, X } from "lucide-react";
import { formatBytes } from "@/lib/format";
import { GITHUB_REPO_SLUG, GITHUB_REPO_URL } from "@/lib/links";
import type { PublicReleaseDto } from "@/lib/releases";
import { GithubMark } from "./GithubMark";
import { PortalNav } from "./PortalNav";

type SceneId = "lens" | "cards" | "tools" | "ai";

const SCENES: { id: SceneId; name: string; desc: string; short: string }[] = [
  {
    id: "lens",
    name: "贴边划译",
    short: "贴边划译",
    desc: "拖近屏幕日文自动吸附，松手译卡、按住透视",
  },
  {
    id: "cards",
    name: "日语出示卡",
    short: "出示卡",
    desc: "忌口过敏、便利店沟通、个人地址片假名一键亮屏",
  },
  {
    id: "tools",
    name: "断网小工具",
    short: "小工具",
    desc: "三币种汇率走势、和历换算、租房坪畳、应急电话",
  },
  {
    id: "ai",
    name: "AI 自定义",
    short: "AI 自定义",
    desc: "自备模型与 Prompt，一句话让 AI 造专属小工具",
  },
];

const VIDEO_PHASES = [
  { label: "拖近段落自动吸附", step: "1 / 3", seekSec: 1.3 },
  { label: "松手原地出译卡", step: "2 / 3", seekSec: 3.8 },
  { label: "按住透视日文原图", step: "3 / 3", seekSec: 5.8 },
];

const SANDBOX_ITEMS = [
  {
    title: "靠近段落自动吸附",
    desc: "自动识别文字边界，不用自己慢慢拉框。",
    jp: "国民健康保険料のお支払い方法",
    zh: "国民健康保险费的缴纳方式",
    meta: "标题块 · 120ms",
    isHeading: true,
  },
  {
    title: "松手原地出译卡",
    desc: "离线先出、AI 紧随精校，看完随手划走。",
    jp: "毎月15日頃に区役所から納付書が郵送されます。コンビニまたはモバイル決済で期限内にお支払いください。",
    zh: "每月 15 日左右，区役所会邮寄缴费通知书。请在截止日期前前往便利店，或使用手机支付完成缴纳。",
    meta: "离线 + AI 精校 · 180ms",
    isHeading: false,
  },
  {
    title: "按住透视原图",
    desc: "译卡淡隐仅留虚线框，对照日文原字零残影。",
    jp: "口座振替をご登録済みの方は、毎月末日に自動で引き落とされるため、窓口でのお手続きは不要です。",
    zh: "已登记银行自动扣款的用户将在每月底自动扣缴，无需前往区役所窗口办理。",
    meta: "按住透视 · 零残影",
    isHeading: false,
  },
];

const SHOW_CARDS = [
  {
    tab: "忌口过敏卡",
    cat: "餐厅点单 · 全屏出示给店员",
    ja: "甲殻類（えび・かに）アレルギーがあります。抜いていただけますか？",
    kana: "こうかくるい（えび・かに）アレルギーがあります。ぬいていただけますか？",
    zh: "我对虾蟹甲壳类过敏，可以去掉不要放吗？支持自由新增常用短语卡。",
  },
  {
    tab: "个人地址名片",
    cat: "填表 / 快递 · 个人片假名地址卡",
    ja: "〒155-0031 東京都世田谷区北沢 2-14-8 下北沢メゾン 302",
    kana: "氏名：林 悠真（リン ユウマ） · TEL：080-0000-0123",
    zh: "办理手续、医院初诊或收快递时直接亮屏，含片假名读音与紧急联系人。",
  },
  {
    tab: "便利店 / 免税",
    cat: "便利店 / 药妆结账 · 快捷短语卡",
    ja: "免税（めんぜい）をお願いできますか？袋は大丈夫です。",
    kana: "めんぜい をおねがいできますか？ ふくろは だいじょうぶです。",
    zh: "请问可以办理免税吗？不需要塑料袋。支持慢速朗读或大字全屏展示。",
  },
];

interface LandingExperienceProps {
  latest: PublicReleaseDto | null;
  totalReleases: number;
  qrDataUrl: string | null;
}

export function LandingExperience({
  latest,
  totalReleases,
  qrDataUrl,
}: LandingExperienceProps) {
  const [activeScene, setActiveScene] = useState<SceneId>("lens");
  const [videoPhase, setVideoPhase] = useState(0);
  const [videoPaused, setVideoPaused] = useState(false);

  const [sandboxIdx, setSandboxIdx] = useState(1);
  const [glideStyle, setGlideStyle] = useState<{ top: number; height: number }>({
    top: 0,
    height: 48,
  });
  const [xrayHolding, setXrayHolding] = useState(false);

  const [cardIdx, setCardIdx] = useState(0);
  const [cardFullscreen, setCardFullscreen] = useState(false);
  const [qrOpen, setQrOpen] = useState(false);
  const [isWechat, setIsWechat] = useState(false);

  const videoRef = useRef<HTMLVideoElement | null>(null);
  const sbTargetRefs = useRef<(HTMLButtonElement | null)[]>([]);

  useEffect(() => {
    if (typeof navigator !== "undefined" && /MicroMessenger/i.test(navigator.userAgent)) {
      setIsWechat(true);
    }
  }, []);

  const syncGlideRect = useCallback((idx: number) => {
    const el = sbTargetRefs.current[idx];
    if (!el) return;
    setGlideStyle({ top: el.offsetTop, height: el.offsetHeight });
  }, []);

  useEffect(() => {
    syncGlideRect(sandboxIdx);
    const el = sbTargetRefs.current[sandboxIdx];
    if (!el || typeof ResizeObserver === "undefined") return;
    const ro = new ResizeObserver(() => syncGlideRect(sandboxIdx));
    ro.observe(el);
    return () => ro.disconnect();
  }, [sandboxIdx, syncGlideRect]);

  useEffect(() => {
    const stopXray = () => setXrayHolding(false);
    window.addEventListener("pointerup", stopXray);
    window.addEventListener("pointercancel", stopXray);
    return () => {
      window.removeEventListener("pointerup", stopXray);
      window.removeEventListener("pointercancel", stopXray);
    };
  }, []);

  useEffect(() => {
    if (!qrOpen && !cardFullscreen) return;
    const prevOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        setQrOpen(false);
        setCardFullscreen(false);
      }
    };
    window.addEventListener("keydown", onKey);
    return () => {
      document.body.style.overflow = prevOverflow;
      window.removeEventListener("keydown", onKey);
    };
  }, [qrOpen, cardFullscreen]);

  const toggleVideo = () => {
    const v = videoRef.current;
    if (!v) return;
    if (v.paused) {
      v.play().catch(() => {});
      setVideoPaused(false);
    } else {
      v.pause();
      setVideoPaused(true);
    }
  };

  const seekVideoPhase = (phaseIdx: number) => {
    const v = videoRef.current;
    const target = VIDEO_PHASES[phaseIdx];
    if (!target) return;
    setVideoPhase(phaseIdx);
    if (v) {
      v.currentTime = target.seekSec;
      if (v.paused) {
        v.play().catch(() => {});
        setVideoPaused(false);
      }
    }
  };

  const handleTimeUpdate = () => {
    const t = videoRef.current?.currentTime ?? 0;
    const next = t < 2.6 ? 0 : t < 5.2 ? 1 : 2;
    setVideoPhase((prev) => (prev === next ? prev : next));
  };

  const currentCard = SHOW_CARDS[cardIdx];

  return (
    <div className="min-h-screen overflow-x-clip">
      <PortalNav
        active="home"
        downloadHref={latest?.downloadPath ?? null}
        latestVersion={latest?.versionName ?? null}
      />

      {isWechat && (
        <div
          className="border-b px-4 py-2.5 text-center text-xs"
          style={{
            backgroundColor: "var(--accent-soft)",
            borderColor: "var(--accent-line)",
            color: "var(--ink)",
          }}
        >
          微信内无法直接下载 APK，请点右上角 <strong>···</strong> 选择「在浏览器中打开」。
        </div>
      )}

      <main className="mx-auto max-w-[1160px] px-4 pb-20 sm:px-10">
        {/* 首屏：左排字与 4 项功能目录 × 右真实 Android 实机舞台 */}
        <section className="grid items-center gap-10 py-10 sm:py-14 lg:min-h-[calc(100vh-64px)] lg:grid-cols-[1.06fr_0.94fr] lg:gap-14">
          <div>
            <p className="text-xs sm:text-[13px]" style={{ color: "var(--ink-3)" }}>
              Android 本地优先 · 面向在日日常
            </p>

            <h1
              className="mt-3 text-[34px] font-bold leading-[1.15] tracking-[-0.03em] sm:text-[50px] lg:text-[52px]"
              style={{ color: "var(--ink)" }}
            >
              在日生活的
              <br />
              随身工具箱。
            </h1>

            <p
              className="mt-4 max-w-[460px] text-[14.5px] leading-[1.68] sm:text-[15.5px]"
              style={{ color: "var(--ink-2)" }}
            >
              屏幕划译、全屏日语出示卡、汇率与和历换算、拍照读信，也可以自备模型或让 AI 生成小工具。
            </p>

            {/* 下载与扫码操作 */}
            <div className="mt-6 flex flex-wrap items-center gap-2.5 sm:mt-7">
              {latest ? (
                <a
                  href={latest.downloadPath}
                  className="inline-flex h-11 w-full items-center justify-center gap-2 rounded-[11px] px-5 text-sm font-semibold transition-[opacity,transform] hover:opacity-90 active:scale-[0.96] sm:w-auto"
                  style={{ backgroundColor: "var(--cta-bg)", color: "var(--cta-ink)" }}
                >
                  <Download className="h-4 w-4" />
                  <span>下载 Android 版</span>
                </a>
              ) : (
                <Link
                  href="/admin"
                  className="btn-outline-surface inline-flex h-11 items-center gap-2 rounded-[11px] border px-5 text-sm font-medium"
                >
                  <span>前往控制台发布版本</span>
                </Link>
              )}

              {qrDataUrl && (
                <button
                  type="button"
                  onClick={() => setQrOpen(true)}
                  className="btn-outline-surface hidden h-11 items-center rounded-[11px] border px-4 text-[13.5px] font-medium sm:inline-flex"
                >
                  扫码安装
                </button>
              )}

              <Link
                href="/changelog"
                className="nav-link hidden h-11 items-center px-2 text-[13.5px] sm:inline-flex"
              >
                更新日志 ↗
              </Link>
            </div>

            <div
              className="mt-3 flex flex-wrap items-center justify-center gap-x-2 gap-y-1 font-mono text-xs tabular-nums sm:justify-start"
              style={{ color: "var(--ink-3)" }}
            >
              {latest && (
                <>
                  <span>v{latest.versionName}</span>
                  <span>·</span>
                  <span>{formatBytes(latest.sizeBytes)}</span>
                  <span>·</span>
                </>
              )}
              <span>Android 10+</span>
              <span>·</span>
              <span>免登录直接用</span>
              <span>·</span>
              <a
                href={GITHUB_REPO_URL}
                target="_blank"
                rel="noopener noreferrer"
                className="inline-flex items-center gap-1 transition-colors hover:underline"
                style={{ color: "var(--ink-2)" }}
              >
                <GithubMark className="h-3 w-3" />
                <span>AGPL-3.0 开源 ↗</span>
              </a>
            </div>

            {/* 桌面端 4 项垂直功能目录（直接控制右侧手机画面） */}
            <div
              className="mt-9 hidden border-t lg:block"
              style={{ borderColor: "var(--line)" }}
              role="tablist"
              aria-label="实机画面切换"
            >
              {SCENES.map((scene, idx) => {
                const active = activeScene === scene.id;
                return (
                  <button
                    key={scene.id}
                    type="button"
                    role="tab"
                    aria-selected={active}
                    onClick={() => setActiveScene(scene.id)}
                    className="group relative grid w-full grid-cols-[28px_112px_1fr] items-center gap-2.5 border-b px-1 py-3 text-left transition-colors hover:bg-[var(--bg-elev)]/60"
                    style={{ borderColor: "var(--line)" }}
                  >
                    <span
                      aria-hidden="true"
                      className="absolute -left-3.5 top-1/2 w-[2.5px] -translate-y-1/2 rounded-full transition-[height] duration-200"
                      style={{
                        height: active ? 20 : 0,
                        backgroundColor: "var(--accent)",
                      }}
                    />
                    <span
                      className="font-mono text-[11.5px] tabular-nums"
                      style={{
                        color: active ? "var(--accent)" : "var(--ink-3)",
                        fontWeight: active ? 600 : 400,
                      }}
                    >
                      0{idx + 1}
                    </span>
                    <span
                      className="text-sm font-semibold transition-colors group-hover:text-[var(--ink)]"
                      style={{ color: active ? "var(--ink)" : "var(--ink-2)" }}
                    >
                      {scene.name}
                    </span>
                    <span
                      className="text-[13px]"
                      style={{ color: active ? "var(--ink-2)" : "var(--ink-3)" }}
                    >
                      {scene.desc}
                    </span>
                  </button>
                );
              })}
            </div>
          </div>

          {/* 右侧：哑光 Android 真机实播舞台 */}
          <div className="relative flex flex-col items-center justify-center py-2">
            <div
              aria-hidden="true"
              className="pointer-events-none absolute -inset-6"
              style={{ background: "var(--ambient-glow)" }}
            />

            <div
              className="relative z-10 w-[308px] rounded-[42px] border border-white/10 p-[9px] sm:w-[332px] sm:rounded-[44px] sm:p-[10px]"
              style={{
                background: "linear-gradient(155deg, var(--bezel-outer), var(--bezel-body))",
                boxShadow: "var(--device-shadow)",
              }}
            >
              {/* 顶框听筒细线 */}
              <div
                aria-hidden="true"
                className="pointer-events-none absolute left-1/2 top-[5px] z-20 h-[3px] w-11 -translate-x-1/2 rounded-full bg-white/15"
              />

              <div
                className="relative aspect-[840/1180] w-full overflow-hidden rounded-[33px] bg-[#11100F] sm:rounded-[34px]"
                style={{ outline: "1px solid rgba(255,255,255,0.08)", outlineOffset: "-1px" }}
              >
                {/* 01: 贴边划译实机视频（支持点击直接暂停/继续，移动端也可控） */}
                <video
                  ref={videoRef}
                  src="/demo/screen-lens-demo.mp4"
                  poster="/demo/screen-lens-poster.jpg"
                  autoPlay
                  muted
                  loop
                  playsInline
                  onTimeUpdate={handleTimeUpdate}
                  onClick={activeScene === "lens" ? toggleVideo : undefined}
                  className={`block h-full w-full object-cover ${activeScene === "lens" ? "cursor-pointer" : ""}`}
                />

                {activeScene === "lens" && videoPaused && (
                  <button
                    type="button"
                    onClick={toggleVideo}
                    aria-label="继续播放演示视频"
                    className="absolute left-1/2 top-1/2 z-10 inline-flex -translate-x-1/2 -translate-y-1/2 items-center gap-1.5 rounded-full border border-white/20 bg-black/75 px-3.5 py-2 text-xs font-medium text-[#F4EFE6] backdrop-blur-md transition-transform active:scale-[0.96]"
                  >
                    <Play className="h-3.5 w-3.5" />
                    <span>已暂停 · 点击继续</span>
                  </button>
                )}

                {/* 02: 日语出示卡真机画面 */}
                <div
                  className="absolute inset-0 flex flex-col gap-3 bg-[#12110F] px-[18px] pb-5 pt-7 text-[#F4EFE6] transition-opacity duration-200"
                  style={{
                    opacity: activeScene === "cards" ? 1 : 0,
                    pointerEvents: activeScene === "cards" ? "auto" : "none",
                  }}
                >
                  <div className="flex items-center justify-between border-b border-white/10 pb-2.5 text-[11.5px] text-[#9E9589]">
                    <strong className="text-[13.5px] text-[#F4EFE6]">常用出示卡</strong>
                    <span className="font-mono">离线全屏展示</span>
                  </div>
                  <div className="rounded-[15px] bg-[#F5F0E6] p-4 text-[#1B1815]">
                    <div className="text-[10.5px] font-semibold text-[#A85E24]">
                      饮食忌口 · 给店员看
                    </div>
                    <div className="mt-2 text-[17.5px] font-bold leading-snug">
                      甲殻類（えび・かに）アレルギーがあります。
                    </div>
                    <div className="mt-1.5 text-[11.5px] text-[#6E665C]">
                      我对虾蟹甲壳类过敏，请不要加入。
                    </div>
                  </div>
                  <div className="rounded-[15px] border border-white/10 bg-[#1B1916] p-3.5">
                    <div className="text-[10.5px] text-[#D99B66]">
                      个人地址名片 · 填表/快递亮卡
                    </div>
                    <div className="mt-1.5 text-sm font-semibold">林 悠真（リン ユウマ）</div>
                    <div className="mt-1 font-mono text-xs text-[#A69E92]">
                      〒155-0031 東京都世田谷区北沢 2-14-8
                    </div>
                    <div className="mt-0.5 text-xs text-[#A69E92]">下北沢メゾン 302 号室</div>
                  </div>
                </div>

                {/* 03: 汇率与断网小工具真机画面 */}
                <div
                  className="absolute inset-0 flex flex-col gap-3 bg-[#12110F] px-[18px] pb-5 pt-7 text-[#F4EFE6] transition-opacity duration-200"
                  style={{
                    opacity: activeScene === "tools" ? 1 : 0,
                    pointerEvents: activeScene === "tools" ? "auto" : "none",
                  }}
                >
                  <div className="flex items-center justify-between border-b border-white/10 pb-2.5 text-[11.5px] text-[#9E9589]">
                    <strong className="text-[13.5px] text-[#F4EFE6]">汇率 &amp; 走势</strong>
                    <span className="font-mono">ECB 1M–1Y</span>
                  </div>
                  <div className="space-y-2.5 rounded-[15px] border border-white/10 bg-[#1B1916] p-3.5 font-mono tabular-nums">
                    <div className="flex items-baseline justify-between text-[13px]">
                      <span className="text-[#9E9589]">JPY 日元</span>
                      <strong className="text-[17px]">¥10,000</strong>
                    </div>
                    <div className="flex items-baseline justify-between text-[13px]">
                      <span className="text-[#9E9589]">CNY 人民币</span>
                      <strong className="text-[17px] text-[#D99B66]">¥468.50</strong>
                    </div>
                    <div className="flex items-baseline justify-between text-[13px]">
                      <span className="text-[#9E9589]">USD 美元</span>
                      <span>$64.90</span>
                    </div>
                  </div>
                  <div className="flex items-center justify-between rounded-[14px] border border-white/10 bg-[#1B1916] px-3.5 py-3 text-xs">
                    <span className="text-[#9E9589]">和历对照</span>
                    <strong className="font-mono tabular-nums">2026 = 令和 8 年</strong>
                  </div>
                  <div className="flex items-center justify-between rounded-[14px] border border-white/10 bg-[#1B1916] px-3.5 py-3 text-xs">
                    <span className="text-[#9E9589]">租房面积</span>
                    <strong className="font-mono tabular-nums">1 畳 ≈ 1.62 ㎡</strong>
                  </div>
                </div>

                {/* 04: AI 自定义工具真机画面 */}
                <div
                  className="absolute inset-0 flex flex-col gap-3 bg-[#12110F] px-[18px] pb-5 pt-7 text-[#F4EFE6] transition-opacity duration-200"
                  style={{
                    opacity: activeScene === "ai" ? 1 : 0,
                    pointerEvents: activeScene === "ai" ? "auto" : "none",
                  }}
                >
                  <div className="flex items-center justify-between border-b border-white/10 pb-2.5 text-[11.5px] text-[#9E9589]">
                    <strong className="text-[13.5px] text-[#F4EFE6]">AI 自造小工具</strong>
                    <span className="font-mono">可二次改写</span>
                  </div>
                  <div className="rounded-[15px] border border-[#D99B66]/35 bg-[#D99B66]/10 p-3.5">
                    <div className="text-[10.5px] font-medium text-[#D99B66]">
                      AI 表单 · 内置示范
                    </div>
                    <div className="mt-1 text-sm font-semibold">日本垃圾分类查询</div>
                    <p className="mt-1 text-xs leading-relaxed text-[#C4BCB0]">
                      输入物品或拍包装，按所在区规则直接给出可燃、资源或粗大垃圾分类。
                    </p>
                  </div>
                  <div className="rounded-[15px] border border-white/10 bg-[#1B1916] p-3.5">
                    <div className="text-[10.5px] font-medium text-[#7EC098]">
                      离线互动工具 · 内置示范
                    </div>
                    <div className="mt-1 text-sm font-semibold">初期租房费用计算器</div>
                    <p className="mt-1 text-xs leading-relaxed text-[#A69E92]">
                      敷金、礼金、仲介与保证会社一键算总价，也可让 AI 按需求改动。
                    </p>
                  </div>
                </div>
              </div>
            </div>

            {/* 桌面端轻旁注（3 段进度条均可点击直跳对应演示阶段） */}
            <div
              className="absolute -right-2 bottom-14 z-20 hidden w-[178px] rounded-[13px] border px-3.5 py-2.5 shadow-2xl backdrop-blur-md transition-opacity duration-200 lg:block"
              style={{
                backgroundColor: "color-mix(in srgb, var(--bg-elev) 92%, transparent)",
                borderColor: "var(--line-strong)",
                opacity: activeScene === "lens" ? 1 : 0,
                pointerEvents: activeScene === "lens" ? "auto" : "none",
              }}
            >
              <div className="font-mono text-[10px] tabular-nums" style={{ color: "var(--accent)" }}>
                {VIDEO_PHASES[videoPhase].step}
              </div>
              <div className="mt-0.5 text-[12.5px] font-semibold" style={{ color: "var(--ink)" }}>
                {VIDEO_PHASES[videoPhase].label}
              </div>
              <div className="mt-2 flex items-center justify-between gap-2">
                <div className="flex items-center gap-1">
                  {VIDEO_PHASES.map((phase, i) => (
                    <button
                      key={phase.step}
                      type="button"
                      onClick={() => seekVideoPhase(i)}
                      title={`跳至：${phase.label}`}
                      aria-label={`跳至阶段 ${i + 1}：${phase.label}`}
                      className="flex h-4 items-center px-0.5"
                    >
                      <span
                        className="block h-[3px] rounded-full transition-[width,background-color] duration-200"
                        style={{
                          width: videoPhase === i ? 22 : 13,
                          backgroundColor: videoPhase === i ? "var(--accent)" : "var(--line-strong)",
                        }}
                      />
                    </button>
                  ))}
                </div>
                <button
                  type="button"
                  onClick={toggleVideo}
                  aria-label={videoPaused ? "播放演示视频" : "暂停演示视频"}
                  className="icon-control inline-flex h-6 w-6 items-center justify-center rounded-full border"
                >
                  {videoPaused ? <Play className="h-3 w-3" /> : <Pause className="h-3 w-3" />}
                </button>
              </div>
            </div>

            {/* 手机端底部 4 项细线切换条 */}
            <div className="mt-5 w-full max-w-[340px] lg:hidden">
              <div
                className="grid grid-cols-4 border-y"
                style={{ borderColor: "var(--line)" }}
                role="tablist"
                aria-label="实机画面切换"
              >
                {SCENES.map((scene) => {
                  const active = activeScene === scene.id;
                  return (
                    <button
                      key={scene.id}
                      type="button"
                      role="tab"
                      aria-selected={active}
                      onClick={() => setActiveScene(scene.id)}
                      className="relative py-2.5 text-center text-xs transition-colors"
                      style={{
                        color: active ? "var(--ink)" : "var(--ink-3)",
                        fontWeight: active ? 600 : 400,
                      }}
                    >
                      {scene.short}
                      {active && (
                        <span
                          className="absolute inset-x-2 -bottom-px h-0.5 rounded-full"
                          style={{ backgroundColor: "var(--accent)" }}
                        />
                      )}
                    </button>
                  );
                })}
              </div>
              <p className="mt-2.5 text-center text-xs leading-relaxed" style={{ color: "var(--ink-2)" }}>
                {SCENES.find((s) => s.id === activeScene)?.desc}
              </p>
            </div>
          </div>
        </section>

        {/* 区块一：屏幕贴边划译（在线试玩滑移吸附 + 按住透视） */}
        <section
          id="tryout"
          className="scroll-mt-20 border-t py-16 sm:py-20"
          style={{ borderColor: "var(--line)" }}
        >
          <div className="grid gap-10 lg:grid-cols-[350px_1fr] lg:items-start lg:gap-14">
            <div>
              <h2
                className="text-2xl font-bold tracking-tight sm:text-[32px] sm:leading-[1.22]"
                style={{ color: "var(--ink)" }}
              >
                不截屏，也不切应用。
              </h2>
              <p className="mt-2.5 text-sm leading-relaxed sm:text-[15px]" style={{ color: "var(--ink-2)" }}>
                看日文网页、点餐 App 或手机通知时，拖出悬浮球就能原地译出。点任意一段日文试一下。
              </p>

              <div className="mt-6 flex flex-col gap-1">
                {SANDBOX_ITEMS.map((item, idx) => {
                  const active = sandboxIdx === idx;
                  return (
                    <button
                      key={item.title}
                      type="button"
                      onClick={() => setSandboxIdx(idx)}
                      className="w-full rounded-[11px] border px-3.5 py-3 text-left transition-colors hover:bg-[var(--bg-elev)]/60"
                      style={{
                        backgroundColor: active ? "var(--bg-elev)" : undefined,
                        borderColor: active ? "var(--accent-line)" : "transparent",
                      }}
                    >
                      <div className="text-sm font-semibold" style={{ color: "var(--ink)" }}>
                        {item.title}
                      </div>
                      <p className="mt-0.5 text-[12.5px] leading-relaxed" style={{ color: "var(--ink-2)" }}>
                        {item.desc}
                      </p>
                    </button>
                  );
                })}
              </div>
            </div>

            <div
              className="overflow-hidden rounded-[18px] border"
              style={{ backgroundColor: "var(--bg-elev)", borderColor: "var(--line-strong)" }}
            >
              <div
                className="flex h-10 items-center justify-between gap-3 border-b px-4 font-mono text-[11.5px]"
                style={{
                  backgroundColor: "var(--bg-2)",
                  borderColor: "var(--line)",
                  color: "var(--ink-3)",
                }}
              >
                <span className="min-w-0 truncate">shibuya-guide.jp/insurance/payment</span>
                <span className="shrink-0 whitespace-nowrap" style={{ color: "var(--accent)" }}>
                  点击日文试试吸附
                </span>
              </div>

              <div className="p-5 sm:p-6">
                <div className="relative">
                  {/* 真实物理滑移磁吸框 */}
                  <div
                    aria-hidden="true"
                    className="pointer-events-none absolute inset-x-0 z-10 rounded-[11px] border-[1.5px] transition-[top,height,background-color] duration-300 ease-[cubic-bezier(0.22,1,0.36,1)]"
                    style={{
                      top: glideStyle.top,
                      height: glideStyle.height,
                      borderColor: "var(--accent)",
                      borderStyle: xrayHolding ? "dashed" : "solid",
                      backgroundColor: xrayHolding ? "transparent" : "var(--accent-soft)",
                    }}
                  >
                    <span
                      className="absolute -top-2.5 right-2.5 rounded-full border px-2 py-0.5 text-[10.5px] font-semibold transition-opacity duration-150"
                      style={{
                        backgroundColor: "var(--bg-elev)",
                        borderColor: "var(--accent-line)",
                        color: "var(--accent)",
                        opacity: xrayHolding ? 0 : 1,
                      }}
                    >
                      已吸附文字块
                    </span>
                  </div>

                  {SANDBOX_ITEMS.map((item, idx) => (
                    <button
                      key={item.title}
                      ref={(el) => {
                        sbTargetRefs.current[idx] = el;
                      }}
                      type="button"
                      onClick={() => setSandboxIdx(idx)}
                      className="relative z-20 mb-2 block w-full rounded-[11px] px-3.5 py-3 text-left last:mb-0"
                    >
                      <div
                        className={
                          item.isHeading
                            ? "text-[17px] font-bold sm:text-[19px]"
                            : "text-[13.5px] leading-[1.7] sm:text-sm"
                        }
                        style={{ color: item.isHeading ? "var(--ink)" : "var(--ink-2)" }}
                      >
                        {item.jp}
                      </div>
                    </button>
                  ))}
                </div>

                {/* 译卡 + 透视底部安全区胶囊 */}
                <div className="relative mt-4">
                  <div
                    className="rounded-[13px] border p-4 transition-[opacity,transform] duration-150 sm:p-[18px]"
                    style={{
                      backgroundColor: "var(--bg-2)",
                      borderColor: "var(--accent-line)",
                      opacity: xrayHolding ? 0.03 : 1,
                      transform: xrayHolding ? "scale(0.99)" : "scale(1)",
                    }}
                  >
                    <div className="text-[14.5px] font-medium leading-relaxed" style={{ color: "var(--ink)" }}>
                      {SANDBOX_ITEMS[sandboxIdx].zh}
                    </div>
                    <div
                      className="mt-3 flex flex-wrap items-center justify-between gap-2 border-t pt-2.5"
                      style={{ borderColor: "var(--line)" }}
                    >
                      <button
                        type="button"
                        onPointerDown={() => setXrayHolding(true)}
                        onPointerUp={() => setXrayHolding(false)}
                        onPointerLeave={() => setXrayHolding(false)}
                        onContextMenu={(e) => e.preventDefault()}
                        onKeyDown={(e) => {
                          if (e.key === " " || e.key === "Enter") {
                            e.preventDefault();
                            setXrayHolding(true);
                          }
                        }}
                        onKeyUp={() => setXrayHolding(false)}
                        className="touch-none select-none rounded-lg border px-3 py-1.5 text-xs font-medium transition-[background-color,color,transform] active:scale-[0.96]"
                        style={{
                          backgroundColor: xrayHolding ? "var(--cta-bg)" : "var(--bg-chip)",
                          borderColor: xrayHolding ? "var(--cta-bg)" : "var(--line-strong)",
                          color: xrayHolding ? "var(--cta-ink)" : "var(--ink)",
                        }}
                      >
                        按住透视原图
                      </button>
                      <span className="font-mono text-[11.5px] tabular-nums" style={{ color: "var(--ink-3)" }}>
                        {SANDBOX_ITEMS[sandboxIdx].meta}
                      </span>
                    </div>
                  </div>

                  <div
                    aria-live="polite"
                    className="pointer-events-none absolute bottom-2.5 left-1/2 -translate-x-1/2 rounded-full border px-3.5 py-1 text-xs font-medium transition-[opacity,transform] duration-150"
                    style={{
                      backgroundColor: "var(--bg-elev)",
                      borderColor: "var(--accent-line)",
                      color: "var(--ink)",
                      opacity: xrayHolding ? 1 : 0,
                      transform: xrayHolding ? "translate(-50%, 0)" : "translate(-50%, 6px)",
                    }}
                  >
                    透视原图 · 松手恢复
                  </div>
                </div>
              </div>
            </div>
          </div>
        </section>

        {/* 区块二：常用日语小卡片 & 7 项断网小工具 */}
        <section
          id="pocket"
          className="scroll-mt-20 border-t py-16 sm:py-20"
          style={{ borderColor: "var(--line)" }}
        >
          <h2
            className="text-2xl font-bold tracking-tight sm:text-[32px] sm:leading-[1.22]"
            style={{ color: "var(--ink)" }}
          >
            常用日语小卡片，与 7 项断网小工具。
          </h2>
          <p className="mt-2.5 max-w-[520px] text-sm leading-relaxed sm:text-[15px]" style={{ color: "var(--ink-2)" }}>
            去便利店、餐厅、诊所或区役所，开口卡壳时直接亮出全屏和纸卡片；高频换算工具全部离线可用。
          </p>

          <div className="mt-8 grid gap-10 lg:grid-cols-[1.05fr_0.95fr] lg:items-start">
            <div>
              <div className="mb-3.5 flex flex-wrap items-center justify-between gap-2">
                <div className="flex flex-wrap gap-2" role="tablist" aria-label="出示卡示例">
                  {SHOW_CARDS.map((card, idx) => {
                    const active = cardIdx === idx;
                    return (
                      <button
                        key={card.tab}
                        type="button"
                        role="tab"
                        aria-selected={active}
                        onClick={() => setCardIdx(idx)}
                        className="rounded-full border px-3.5 py-1.5 text-xs font-medium transition-[background-color,color,border-color,transform] active:scale-[0.96]"
                        style={{
                          backgroundColor: active ? "var(--cta-bg)" : "transparent",
                          borderColor: active ? "var(--cta-bg)" : "var(--line-strong)",
                          color: active ? "var(--cta-ink)" : "var(--ink-2)",
                        }}
                      >
                        {card.tab}
                      </button>
                    );
                  })}
                </div>

                <button
                  type="button"
                  onClick={() => setCardFullscreen(true)}
                  className="nav-link inline-flex items-center gap-1 text-xs"
                >
                  <Maximize2 className="h-3.5 w-3.5" />
                  <span>全屏亮卡预览</span>
                </button>
              </div>

              {/* 真实全屏和纸出示卡预览 */}
              <div
                className="flex min-h-[228px] flex-col justify-between rounded-[18px] border bg-[#F5F0E6] p-6 text-[#1B1815] sm:p-7"
                style={{ borderColor: "var(--line-strong)" }}
              >
                <div>
                  <div className="text-[11px] font-semibold tracking-wide text-[#A85E24]">
                    {currentCard.cat}
                  </div>
                  <div className="mt-2.5 text-[21px] font-bold leading-[1.4] tracking-tight sm:text-[23px]">
                    {currentCard.ja}
                  </div>
                  <div className="mt-1.5 text-xs text-[#6E665C]">{currentCard.kana}</div>
                </div>
                <div className="mt-4 border-t border-[#1B1815]/12 pt-3 text-[13px] text-[#5E574D]">
                  {currentCard.zh}
                </div>
              </div>
            </div>

            <div className="border-t" style={{ borderColor: "var(--line)" }}>
              {[
                {
                  name: "三币种汇率 & 1M–1Y 走势",
                  desc: "JPY / CNY / USD 同屏直算，附欧洲央行历史曲线与 AI 换汇顾问。",
                  val: "4.685",
                },
                {
                  name: "和历 / 西历换算",
                  desc: "令和、平成、昭和年份与出生年份一秒对照，填表格不用算。",
                  val: "令和 8 年",
                },
                {
                  name: "租房坪 / 畳 / ㎡ 与尺码换算",
                  desc: "看房面积、衣物鞋码离线速查，附五十音表与应急求助号码。",
                  val: "1 畳 = 1.62㎡",
                },
                {
                  name: "首页工具栏自由排序",
                  desc: "原生工具、快拍预设与自造工具平权管理，常用的置顶，不用的隐藏。",
                  val: "自由置顶",
                },
              ].map((tool) => (
                <div
                  key={tool.name}
                  className="flex items-baseline justify-between gap-4 border-b py-4"
                  style={{ borderColor: "var(--line)" }}
                >
                  <div>
                    <div className="text-[14.5px] font-semibold" style={{ color: "var(--ink)" }}>
                      {tool.name}
                    </div>
                    <p className="mt-1 text-[13px] leading-relaxed" style={{ color: "var(--ink-2)" }}>
                      {tool.desc}
                    </p>
                  </div>
                  <span
                    className="shrink-0 font-mono text-xs tabular-nums"
                    style={{ color: "var(--accent)" }}
                  >
                    {tool.val}
                  </span>
                </div>
              ))}
            </div>
          </div>
        </section>

        {/* 区块三：AI 自定义、拍照读信与本机优先 */}
        <section
          id="ai"
          className="scroll-mt-20 border-t py-16 sm:py-20"
          style={{ borderColor: "var(--line)" }}
        >
          <h2
            className="text-2xl font-bold tracking-tight sm:text-[32px] sm:leading-[1.22]"
            style={{ color: "var(--ink)" }}
          >
            按你的习惯自定义 AI，也能自己造工具。
          </h2>
          <p className="mt-2.5 max-w-[500px] text-sm leading-relaxed sm:text-[15px]" style={{ color: "var(--ink-2)" }}>
            模型、Prompt 都可以自己改，缺什么小工具也能让 AI 直接生成。
          </p>

          <div
            className="mt-8 grid border-y md:grid-cols-3"
            style={{ borderColor: "var(--line)" }}
          >
            <div className="flex flex-col gap-3 py-7 md:pr-7">
              <h3 className="text-[17px] font-semibold" style={{ color: "var(--ink)" }}>
                一句话让 AI 造小工具
              </h3>
              <p className="text-[13.5px] leading-relaxed" style={{ color: "var(--ink-2)" }}>
                支持「AI 原生表单」和「离线互动小工具」双轨生成，装进首页工具栏随时用，也能让 AI 二次改写。
              </p>
              <div
                className="mt-auto rounded-[11px] border px-3.5 py-3 text-xs leading-relaxed"
                style={{
                  backgroundColor: "var(--bg-elev)",
                  borderColor: "var(--line)",
                  color: "var(--ink-2)",
                }}
              >
                内置示范：<strong style={{ color: "var(--ink)" }}>日本垃圾分类查询</strong>（AI 表单）与{" "}
                <strong style={{ color: "var(--ink)" }}>初期租房费用计算器</strong>（离线互动微应用）。
              </div>
            </div>

            <div
              className="flex flex-col gap-3 border-t py-7 md:border-l md:border-t-0 md:px-7"
              style={{ borderColor: "var(--line)" }}
            >
              <h3 className="text-[17px] font-semibold" style={{ color: "var(--ink)" }}>
                拍照读信与离线长录音
              </h3>
              <p className="text-[13.5px] leading-relaxed" style={{ color: "var(--ink-2)" }}>
                内置公文账单、医嘱药袋、租房避坑、菜单点菜等 6 套 Prompt，均可改写；长录音支持 SenseVoice / Moonshine 端侧离线转写。
              </p>
              <div
                className="mt-auto rounded-[11px] border px-3.5 py-3 text-xs leading-relaxed"
                style={{
                  backgroundColor: "var(--bg-elev)",
                  borderColor: "var(--line)",
                  color: "var(--ink-2)",
                }}
              >
                解读默认先给 <strong style={{ color: "var(--ink)" }}>核心结论与行动项</strong>（金额、截止日、是否需要跑窗口）。
              </div>
            </div>

            <div
              className="flex flex-col gap-3 border-t py-7 md:border-l md:border-t-0 md:pl-7"
              style={{ borderColor: "var(--line)" }}
            >
              <h3 className="text-[17px] font-semibold" style={{ color: "var(--ink)" }}>
                自备模型，数据留在本机
              </h3>
              <p className="text-[13.5px] leading-relaxed" style={{ color: "var(--ink-2)" }}>
                兼容 Gemini 与 OpenAI 协议，一键拉取模型列表，不同场景可分派快/强模型。密钥存 Android Keystore，直连端点。
              </p>
              <div
                className="mt-auto rounded-[11px] border px-3.5 py-3 text-xs leading-relaxed"
                style={{
                  backgroundColor: "var(--bg-elev)",
                  borderColor: "var(--line)",
                  color: "var(--ink-2)",
                }}
              >
                日常照片、录音和历史记录默认{" "}
                <strong style={{ color: "var(--ink)" }}>100% 留在手机本地</strong>，无广告、免强制账号。
              </div>
            </div>
          </div>
        </section>

        {/* 最新版本单行条 */}
        <section
          className="flex flex-col items-start justify-between gap-3 border-b py-5 sm:flex-row sm:items-center"
          style={{ borderColor: "var(--line)" }}
        >
          <div className="flex flex-wrap items-center gap-3 text-sm">
            <span
              className="rounded-md border px-2 py-0.5 font-mono text-xs font-semibold tabular-nums"
              style={{
                backgroundColor: "var(--accent-soft)",
                borderColor: "var(--accent-line)",
                color: "var(--accent)",
              }}
            >
              {latest ? `v${latest.versionName}` : "更新日志"}
            </span>
            <span style={{ color: "var(--ink)" }}>
              {latest?.title && latest.title !== `v${latest.versionName}`
                ? latest.title
                : "查看历次功能更新与修复记录"}
            </span>
          </div>
          <Link
            href="/changelog"
            className="shrink-0 font-mono text-xs hover:underline sm:text-[13px]"
            style={{ color: "var(--accent)" }}
          >
            {totalReleases > 0 ? `全部 ${totalReleases} 个版本 ↗` : "查看更新日志 ↗"}
          </Link>
        </section>

        {/* 页脚 */}
        <footer className="flex flex-col items-start justify-between gap-6 pt-12 sm:flex-row sm:items-end">
          <div>
            <div className="flex items-center gap-2.5">
              <img
                src="/brand/app-icon.png"
                alt="万事屋"
                className="h-7 w-7 rounded-[7.5px] object-cover"
                style={{ outline: "1px solid var(--img-outline)", outlineOffset: "-1px" }}
              />
              <strong className="text-[15.5px]" style={{ color: "var(--ink)" }}>
                万事屋 Yorozuya
              </strong>
            </div>
            <p className="mt-2.5 text-xs sm:text-[13px]" style={{ color: "var(--ink-3)" }}>
              微信内无法直接下载时，请点右上角「··· → 在浏览器中打开」。覆盖安装保留全部本地数据。
            </p>
            <p className="mt-1.5 font-mono text-xs" style={{ color: "var(--ink-3)" }}>
              AGPL-3.0 开源 ·{" "}
              <a
                href={GITHUB_REPO_URL}
                target="_blank"
                rel="noopener noreferrer"
                className="hover:underline"
                style={{ color: "var(--ink-2)" }}
              >
                github.com/{GITHUB_REPO_SLUG} ↗
              </a>
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-2.5">
            {latest && (
              <a
                href={latest.downloadPath}
                className="inline-flex h-10 items-center rounded-[10px] px-4 text-sm font-semibold transition-[opacity,transform] hover:opacity-90 active:scale-[0.96]"
                style={{ backgroundColor: "var(--cta-bg)", color: "var(--cta-ink)" }}
              >
                下载 Android 版
              </a>
            )}
            {qrDataUrl && (
              <button
                type="button"
                onClick={() => setQrOpen(true)}
                className="btn-outline-surface hidden h-10 items-center rounded-[10px] border px-4 text-sm font-medium sm:inline-flex"
              >
                扫码安装
              </button>
            )}
            <Link
              href="/faq"
              className="btn-outline-surface inline-flex h-10 items-center rounded-[10px] border px-4 text-sm font-medium"
            >
              常见问题 FAQ
            </Link>
            <a
              href={GITHUB_REPO_URL}
              target="_blank"
              rel="noopener noreferrer"
              className="btn-outline-surface inline-flex h-10 items-center gap-1.5 rounded-[10px] border px-4 text-sm font-medium"
            >
              <GithubMark className="h-4 w-4" />
              <span>GitHub</span>
            </a>
          </div>
        </footer>
      </main>

      {/* 全屏和纸出示卡亮屏预览 */}
      {cardFullscreen && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 p-4 backdrop-blur-sm"
          onClick={() => setCardFullscreen(false)}
        >
          <div
            role="dialog"
            aria-modal="true"
            aria-label="全屏出示卡预览"
            onClick={(e) => e.stopPropagation()}
            className="w-full max-w-2xl rounded-3xl bg-[#F5F0E6] p-7 text-[#1B1815] shadow-2xl sm:p-10"
          >
            <div className="flex items-center justify-between gap-4">
              <span className="text-xs font-semibold tracking-wide text-[#A85E24]">
                {currentCard.cat}
              </span>
              <button
                type="button"
                onClick={() => setCardFullscreen(false)}
                aria-label="关闭全屏卡片"
                className="inline-flex h-8 w-8 items-center justify-center rounded-full bg-[#1B1815]/8 text-[#1B1815] transition-colors hover:bg-[#1B1815]/14"
              >
                <X className="h-4 w-4" />
              </button>
            </div>
            <div className="mt-6 text-3xl font-bold leading-[1.4] tracking-tight sm:text-4xl">
              {currentCard.ja}
            </div>
            <div className="mt-3 text-sm text-[#6E665C] sm:text-base">{currentCard.kana}</div>
            <div className="mt-8 border-t border-[#1B1815]/12 pt-4 text-sm text-[#5E574D]">
              {currentCard.zh}
            </div>
          </div>
        </div>
      )}

      {/* 扫码安装弹窗 */}
      {qrOpen && qrDataUrl && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/65 p-4 backdrop-blur-sm"
          onClick={() => setQrOpen(false)}
        >
          <div
            role="dialog"
            aria-modal="true"
            aria-labelledby="qr-modal-title"
            onClick={(e) => e.stopPropagation()}
            className="w-full max-w-[312px] rounded-2xl border p-6 text-center shadow-2xl"
            style={{ backgroundColor: "var(--bg-elev)", borderColor: "var(--line-strong)" }}
          >
            <div className="flex items-center justify-between">
              <h2 id="qr-modal-title" className="text-[15px] font-semibold" style={{ color: "var(--ink)" }}>
                手机扫码下载 Android 版
              </h2>
              <button
                type="button"
                onClick={() => setQrOpen(false)}
                aria-label="关闭弹窗"
                className="icon-control inline-flex h-7 w-7 items-center justify-center rounded-full border border-transparent"
              >
                <X className="h-4 w-4" />
              </button>
            </div>
            {latest && (
              <p className="mt-1 text-left font-mono text-xs tabular-nums" style={{ color: "var(--ink-3)" }}>
                v{latest.versionName} · {formatBytes(latest.sizeBytes)} · 覆盖安装不丢数据
              </p>
            )}
            <div className="mx-auto my-5 inline-block rounded-xl bg-[#F5F0E6] p-2.5">
              <img src={qrDataUrl} alt="Android APK 下载二维码" className="h-44 w-44" />
            </div>
            <p className="text-xs leading-relaxed" style={{ color: "var(--ink-2)" }}>
              用手机相机或浏览器扫码直链下载；若用微信扫码请点右上角在浏览器中打开。
            </p>
          </div>
        </div>
      )}
    </div>
  );
}
