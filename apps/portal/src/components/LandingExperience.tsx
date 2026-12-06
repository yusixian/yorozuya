"use client";

import { useEffect, useRef, useState } from "react";
import Link from "next/link";
import {
  ArrowUpRight,
  Check,
  Copy,
  Download,
  Pause,
  Play,
  QrCode,
  RefreshCw,
  X,
} from "lucide-react";
import { formatBytes } from "@/lib/format";
import type { PublicReleaseDto } from "@/lib/releases";
import { PortalNav } from "./PortalNav";

type SceneId = "lens" | "doc" | "live" | "offline";

const SCENES: { id: SceneId; label: string; module: string; telemetry: string }[] = [
  {
    id: "lens",
    label: "贴边吸附翻译",
    module: "Screen Lens ›",
    telemetry: "已吸附文字块 · 180ms 译出 · 长按透视原图",
  },
  {
    id: "doc",
    label: "拍照解公文",
    module: "Vision OCR ›",
    telemetry: "已识别缴费期限 10/31 · ¥18,400 · 生成 2 条待办",
  },
  {
    id: "live",
    label: "离线同传",
    module: "Audio ASR ›",
    telemetry: "端侧日语识别中 · 延迟 240ms · 断网可用",
  },
  {
    id: "offline",
    label: "断网工具",
    module: "Offline Kit ›",
    telemetry: "税率计算 / 忌口展示卡 / 应急短语 · 0 网络依赖",
  },
];

const SANDBOX_ITEMS = [
  {
    step: "01 · MAGNETIC SNAP",
    title: "靠近段落自动贴边",
    desc: "海獭悬浮球拖到日文附近，识别文字边界自动吸附。",
    jp: "国民健康保険料のお支払い方法",
    zh: "国民健康保险费的缴纳方式",
    isHeading: true,
    meta: "标题块 · 120ms 译出",
  },
  {
    step: "02 · STREAMING CARD",
    title: "松手原地出译卡",
    desc: "离线粗译秒出、AI 紧随精校，不打断浏览上下文。",
    jp: "毎月15日頃に区役所から納付書が郵送されます。コンビニまたはモバイル決済で期限内にお支払いください。",
    zh: "每月 15 日左右，区役所会邮寄缴费通知书。请在截止日期前前往便利店，或使用手机支付完成缴纳。",
    isHeading: false,
    meta: "离线 + AI 精校 · 180ms",
  },
  {
    step: "03 · HOLD TO X-RAY",
    title: "按住透视，松手恢复",
    desc: "译卡淡隐、仅留暖琥珀虚线框，对照原文零残影。",
    jp: "口座振替をご登録済みの方は、毎月末日に自動で引き落とされるため、窓口でのお手続きは不要です。",
    zh: "已登记银行自动扣款的用户将在每月底自动扣缴，无需前往区役所窗口办理。",
    isHeading: false,
    meta: "已启透视兜底 · 零残影",
  },
];

const SAMPLE_CODES = ["482 · 917", "739 · 204", "615 · 842", "904 · 361"];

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
  const [videoPaused, setVideoPaused] = useState(false);
  const [taxRate, setTaxRate] = useState<8 | 10>(8);
  const [sandboxIdx, setSandboxIdx] = useState(1);
  const [xrayHolding, setXrayHolding] = useState(false);
  const [codeIdx, setCodeIdx] = useState(0);
  const [codeCopied, setCodeCopied] = useState(false);
  const [qrOpen, setQrOpen] = useState(false);
  const [isWechat, setIsWechat] = useState(false);
  const [activeRuler, setActiveRuler] = useState(0);

  const videoRef = useRef<HTMLVideoElement | null>(null);

  useEffect(() => {
    if (typeof navigator !== "undefined" && /MicroMessenger/i.test(navigator.userAgent)) {
      setIsWechat(true);
    }
  }, []);

  useEffect(() => {
    const ids = ["hero", "sandbox", "privacy", "release"];
    const elements = ids
      .map((id) => document.getElementById(id))
      .filter((el): el is HTMLElement => Boolean(el));
    if (elements.length === 0) return;

    const observer = new IntersectionObserver(
      (entries) => {
        for (const entry of entries) {
          if (entry.isIntersecting) {
            const idx = ids.indexOf(entry.target.id);
            if (idx >= 0) setActiveRuler(idx);
          }
        }
      },
      { rootMargin: "-35% 0px -45% 0px" },
    );

    elements.forEach((el) => observer.observe(el));
    return () => observer.disconnect();
  }, []);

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
    if (!qrOpen) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") setQrOpen(false);
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [qrOpen]);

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

  const handleCopyCode = () => {
    const raw = SAMPLE_CODES[codeIdx].replace(/\s*·\s*/g, "");
    if (navigator.clipboard) {
      navigator.clipboard.writeText(raw).catch(() => {});
    }
    setCodeCopied(true);
    window.setTimeout(() => setCodeCopied(false), 1400);
  };

  const activeSceneMeta = SCENES.find((s) => s.id === activeScene) ?? SCENES[0];
  const sceneIndex = SCENES.findIndex((s) => s.id === activeScene);

  const getDeckPosition = (id: SceneId): "center" | "left" | "right" | "back" => {
    const idx = SCENES.findIndex((s) => s.id === id);
    if (idx === sceneIndex) return "center";
    if (idx === (sceneIndex + 1) % SCENES.length) return "left";
    if (idx === (sceneIndex + 2) % SCENES.length) return "right";
    return "back";
  };

  const renderSceneBody = (id: SceneId, compact = false) => {
    if (id === "lens") {
      return (
        <div
          className={`relative overflow-hidden bg-[#11100F] ${compact ? "aspect-[840/1180] w-full" : "h-[calc(100%-42px)]"}`}
        >
          <video
            ref={compact ? undefined : videoRef}
            src="/demo/screen-lens-demo.mp4"
            poster="/demo/screen-lens-poster.jpg"
            autoPlay
            muted
            loop
            playsInline
            className="block h-full w-full object-cover object-top"
          />
          {!compact && (
            <button
              type="button"
              onClick={(e) => {
                e.stopPropagation();
                toggleVideo();
              }}
              className="absolute bottom-3.5 right-3.5 inline-flex items-center gap-1.5 rounded-full border border-[#F3EEE5]/15 bg-[#11100F]/85 px-3 py-1.5 font-mono text-[11px] text-[#F3EEE5] backdrop-blur-md transition hover:border-[#D9A773]/50"
            >
              {videoPaused ? <Play className="h-3 w-3" /> : <Pause className="h-3 w-3" />}
              <span>{videoPaused ? "播放" : "暂停"}</span>
            </button>
          )}
        </div>
      );
    }

    if (id === "doc") {
      return (
        <div className="flex h-[calc(100%-42px)] flex-col gap-3.5 p-4 sm:p-5">
          <div
            className="rounded-xl border p-3.5"
            style={{ backgroundColor: "var(--bg-elev)", borderColor: "var(--line)" }}
          >
            <div className="font-mono text-[11px] tracking-wide" style={{ color: "var(--ink-3)" }}>
              渋谷区役所 · 国民健康保険料
            </div>
            <div className="mt-1 text-[15px] font-semibold" style={{ color: "var(--ink)" }}>
              第 5 期 納付通知書
            </div>
            <div
              className="mt-2 flex items-center justify-between font-mono text-xs"
              style={{ color: "var(--ink-2)" }}
            >
              <span>期限：10月31日</span>
              <span>¥18,400</span>
            </div>
          </div>

          <div
            className="rounded-xl border p-3.5"
            style={{ backgroundColor: "var(--accent-soft)", borderColor: "var(--accent-line)" }}
          >
            <div className="text-xs font-semibold" style={{ color: "var(--accent)" }}>
              核心待办 · 已提取
            </div>
            <p className="mt-1.5 text-[13.5px] leading-relaxed" style={{ color: "var(--ink)" }}>
              10 月 31 日前持条码至便利店，或用 PayPay 扫码缴纳 ¥18,400，回执保留 2 年。
            </p>
          </div>

          <div className="space-y-2 text-[13px]" style={{ color: "var(--ink-2)" }}>
            <div
              className="flex items-center justify-between rounded-lg border px-3 py-2.5"
              style={{ backgroundColor: "var(--bg-elev)", borderColor: "var(--line)" }}
            >
              <span>是否需去区役所</span>
              <strong style={{ color: "var(--green)" }}>不用跑窗口</strong>
            </div>
            <div
              className="flex items-center justify-between rounded-lg border px-3 py-2.5"
              style={{ backgroundColor: "var(--bg-elev)", borderColor: "var(--line)" }}
            >
              <span>已绑自动扣款</span>
              <span>月底自动划扣</span>
            </div>
          </div>
        </div>
      );
    }

    if (id === "live") {
      const delays = [0, 0.12, 0.24, 0.36, 0.18, 0.42, 0.08, 0.3, 0.16];
      return (
        <div className="flex h-[calc(100%-42px)] flex-col gap-3.5 p-4 sm:p-5">
          <div
            className="flex h-14 items-center justify-center gap-1.5 rounded-xl border"
            style={{ backgroundColor: "var(--bg-elev)", borderColor: "var(--line)" }}
            aria-hidden="true"
          >
            {delays.map((d, i) => (
              <span
                key={i}
                className="yoru-wave-bar"
                style={{ animationDelay: `${d}s` }}
              />
            ))}
          </div>

          <div
            className="rounded-xl border p-3.5"
            style={{ backgroundColor: "var(--bg-elev)", borderColor: "var(--line)" }}
          >
            <div className="text-xs" style={{ color: "var(--ink-3)" }}>
              「保険証と在留カードをお持ちでしょうか？」
            </div>
            <div className="mt-1.5 text-[14.5px] font-medium leading-snug" style={{ color: "var(--ink)" }}>
              「请问您带医保卡和在留卡了吗？」
            </div>
          </div>

          <div
            className="rounded-xl border p-3.5"
            style={{ backgroundColor: "var(--bg-elev)", borderColor: "var(--line)" }}
          >
            <div className="text-xs" style={{ color: "var(--ink-3)" }}>
              「こちらの窓口で記入をお願いします。」
            </div>
            <div className="mt-1.5 text-[14.5px] font-medium leading-snug" style={{ color: "var(--ink)" }}>
              「请在这个窗口填写表格。」
            </div>
          </div>

          <div className="mt-auto font-mono text-[11.5px]" style={{ color: "var(--ink-3)" }}>
            SenseVoice / Moonshine-JA · 端侧推理 · 断网可用
          </div>
        </div>
      );
    }

    return (
      <div className="flex h-[calc(100%-42px)] flex-col gap-3.5 p-4 sm:p-5">
        <div className="grid grid-cols-2 gap-2">
          {([8, 10] as const).map((rate) => {
            const active = taxRate === rate;
            return (
              <button
                key={rate}
                type="button"
                onClick={(e) => {
                  e.stopPropagation();
                  setTaxRate(rate);
                }}
                className="rounded-lg border px-3 py-2 text-xs font-medium transition"
                style={{
                  backgroundColor: active ? "var(--accent-soft)" : "var(--bg-elev)",
                  borderColor: active ? "var(--accent-line)" : "var(--line)",
                  color: active ? "var(--accent)" : "var(--ink-2)",
                }}
              >
                {rate === 8 ? "8% 食品外带" : "10% 堂食日用"}
              </button>
            );
          })}
        </div>

        <div
          className="flex items-baseline justify-between rounded-xl border px-4 py-3.5 font-mono"
          style={{ backgroundColor: "var(--bg-elev)", borderColor: "var(--line)" }}
        >
          <span className="text-xs" style={{ color: "var(--ink-2)" }}>
            税抜 ¥1,200
          </span>
          <strong className="text-2xl font-bold" style={{ color: "var(--accent)" }}>
            {taxRate === 8 ? "¥1,296" : "¥1,320"}
          </strong>
        </div>

        <div
          className="flex flex-1 flex-col justify-center gap-1.5 rounded-xl border border-dashed p-4"
          style={{ backgroundColor: "var(--bg-elev)", borderColor: "var(--accent-line)" }}
        >
          <div className="font-mono text-[11px]" style={{ color: "var(--accent)" }}>
            点餐忌口全屏展示卡
          </div>
          <div className="text-[17px] font-bold leading-snug" style={{ color: "var(--ink)" }}>
            甲殻類（えび・かに）アレルギーがあります。
          </div>
          <div className="text-xs" style={{ color: "var(--ink-2)" }}>
            我对虾蟹甲壳类过敏，请不要加入。
          </div>
        </div>
      </div>
    );
  };

  return (
    <div className="yoru-grid relative min-h-screen overflow-x-clip">
      {/* 左侧建筑刻度尺（仅大屏显示，不挤占正文） */}
      <aside
        aria-hidden="true"
        className="pointer-events-none fixed bottom-0 left-0 top-16 z-20 hidden w-11 flex-col justify-between border-r py-10 pb-20 font-mono text-[10px] xl:flex"
        style={{ borderColor: "var(--line)" }}
      >
        {["00", "01", "02", "03"].map((label, idx) => {
          const isActive = activeRuler === idx;
          return (
            <div
              key={label}
              className="flex items-center gap-1.5 pl-1 transition-colors"
              style={{ color: isActive ? "var(--accent)" : "var(--ink-3)" }}
            >
              <span
                className="block transition-all"
                style={{
                  width: isActive ? 15 : 9,
                  height: isActive ? 2 : 1,
                  backgroundColor: isActive ? "var(--accent)" : "var(--line-strong)",
                }}
              />
              <span>{label}</span>
            </div>
          );
        })}
      </aside>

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
          微信内无法直接下载 APK，请点击右上角 <strong>···</strong> 选择「在浏览器中打开」。
        </div>
      )}

      <main className="mx-auto max-w-[1180px] px-4 pb-20 sm:px-8 xl:pl-16">
        {/* HERO */}
        <section id="hero" className="pt-12 text-center sm:pt-16">
          <div
            className="inline-flex items-center gap-2 font-mono text-[11.5px] tracking-wider"
            style={{ color: "var(--ink-3)" }}
          >
            <span className="font-semibold" style={{ color: "var(--accent)" }}>
              YOROZUYA
            </span>
            <span>·</span>
            <span>LOCAL-FIRST ANDROID TOOLKIT</span>
          </div>

          <h1
            className="mx-auto mt-5 max-w-3xl text-[30px] font-bold leading-[1.16] tracking-[-0.03em] sm:text-[56px] lg:text-[64px]"
            style={{ color: "var(--ink)" }}
          >
            在日本生活，
            <span
              className="mx-1.5 inline-flex h-8 w-8 overflow-hidden rounded-lg border align-[-5px] shadow-lg sm:mx-2 sm:h-[52px] sm:w-[52px] sm:rounded-2xl sm:align-[-10px]"
              style={{ borderColor: "var(--accent-line)" }}
            >
              <img
                src="/brand/otter-icon-dark.jpg"
                alt=""
                className="h-full w-full object-cover"
              />
            </span>
            <br />
            一拖即译，一拍即懂。
          </h1>

          <p
            className="mx-auto mt-5 max-w-[540px] text-[15px] leading-relaxed sm:text-[16.5px]"
            style={{ color: "var(--ink-2)" }}
          >
            贴边磁吸划译屏幕文字、拍照拆解日文公文、端侧离线日语同传。
            <br className="hidden sm:inline" />
            API Key 只留在本机，家人用 6 位口令 5 秒配好。
          </p>

          {/* 主操作区 */}
          <div className="mt-7 flex flex-wrap items-center justify-center gap-3">
            {latest ? (
              <a
                href={latest.downloadPath}
                className="inline-flex h-11 items-center gap-2 rounded-xl px-5 text-[14.5px] font-semibold shadow-md transition hover:-translate-y-0.5 hover:opacity-95"
                style={{ backgroundColor: "var(--cta-bg)", color: "var(--cta-ink)" }}
              >
                <Download className="h-4 w-4" />
                <span>下载 Android 版</span>
              </a>
            ) : (
              <Link
                href="/admin"
                className="inline-flex h-11 items-center gap-2 rounded-xl border px-5 text-sm font-medium"
                style={{
                  backgroundColor: "var(--bg-elev)",
                  borderColor: "var(--line-strong)",
                  color: "var(--ink-2)",
                }}
              >
                <Download className="h-4 w-4" />
                <span>前往控制台发布首个版本</span>
              </Link>
            )}

            {qrDataUrl && (
              <button
                type="button"
                onClick={() => setQrOpen(true)}
                className="inline-flex h-11 items-center gap-2 rounded-xl border px-4 text-sm font-medium transition hover:border-[var(--accent-line)]"
                style={{
                  backgroundColor: "var(--bg-elev)",
                  borderColor: "var(--line-strong)",
                  color: "var(--ink)",
                }}
              >
                <QrCode className="h-4 w-4" style={{ color: "var(--accent)" }} />
                <span>扫码安装</span>
              </button>
            )}

            <Link
              href="/changelog"
              className="inline-flex h-11 items-center gap-1 px-2.5 text-[13.5px] transition hover:opacity-100"
              style={{ color: "var(--ink-2)" }}
            >
              <span>{latest ? `更新日志 v${latest.versionName}` : "更新日志"}</span>
              <ArrowUpRight className="h-3.5 w-3.5" />
            </Link>
          </div>

          <div
            className="mt-3.5 flex flex-wrap items-center justify-center gap-x-2.5 gap-y-1 font-mono text-xs"
            style={{ color: "var(--ink-3)" }}
          >
            {latest ? (
              <>
                <span>v{latest.versionName}</span>
                <span>·</span>
                <span>{formatBytes(latest.sizeBytes)} APK</span>
                <span>·</span>
              </>
            ) : null}
            <span>Android 10+</span>
            <span>·</span>
            <span>免登录即用</span>
          </div>

          {/* 首屏交互产品舞台：桌面扇形多卡 + 移动单焦卡片 */}
          <div className="mt-10 sm:mt-14">
            {/* Desktop fanned deck */}
            <div className="relative hidden h-[556px] items-center justify-center [perspective:1400px] lg:flex">
              {SCENES.map((scene) => {
                const pos = getDeckPosition(scene.id);
                const isCenter = pos === "center";
                const posStyle: React.CSSProperties =
                  pos === "center"
                    ? {
                        width: 472,
                        height: 536,
                        zIndex: 10,
                        transform: "translate3d(0, 0, 0) rotate(0deg) scale(1)",
                        boxShadow: "var(--shadow-hero)",
                        borderColor: "var(--accent-line)",
                        opacity: 1,
                      }
                    : pos === "left"
                      ? {
                          width: 390,
                          height: 444,
                          zIndex: 4,
                          transform: "translate3d(-345px, 34px, -60px) rotate(-5.5deg) scale(0.94)",
                          boxShadow: "var(--shadow-side)",
                          borderColor: "var(--line-strong)",
                          opacity: 0.72,
                        }
                      : pos === "right"
                        ? {
                            width: 390,
                            height: 444,
                            zIndex: 4,
                            transform: "translate3d(345px, 34px, -60px) rotate(5.5deg) scale(0.94)",
                            boxShadow: "var(--shadow-side)",
                            borderColor: "var(--line-strong)",
                            opacity: 0.72,
                          }
                        : {
                            width: 380,
                            height: 420,
                            zIndex: 1,
                            transform: "translate3d(0, 56px, -160px) scale(0.84)",
                            borderColor: "var(--line)",
                            opacity: 0,
                            pointerEvents: "none",
                          };

                return (
                  <article
                    key={scene.id}
                    onClick={() => {
                      if (!isCenter) setActiveScene(scene.id);
                    }}
                    className={`absolute overflow-hidden rounded-[20px] border text-left transition-all duration-500 ease-[cubic-bezier(0.22,1,0.36,1)] ${
                      isCenter ? "" : "cursor-pointer hover:opacity-95"
                    }`}
                    style={{
                      backgroundColor: "var(--bg-panel)",
                      ...posStyle,
                    }}
                  >
                    <div
                      className="flex h-[42px] items-center justify-between border-b px-4 text-xs"
                      style={{
                        backgroundColor: "var(--bg-elev)",
                        borderColor: "var(--line)",
                        color: "var(--ink-2)",
                      }}
                    >
                      <span>
                        <strong style={{ color: "var(--ink)" }}>{scene.label}</strong>
                      </span>
                      <span
                        className="rounded-md border px-2 py-0.5 font-mono text-[10.5px]"
                        style={{
                          backgroundColor: isCenter ? "var(--accent-soft)" : "var(--bg-chip)",
                          borderColor: isCenter ? "var(--accent-line)" : "var(--line)",
                          color: isCenter ? "var(--accent)" : "var(--ink-3)",
                        }}
                      >
                        {scene.id === "lens"
                          ? "REAL CAPTURE"
                          : scene.id === "doc"
                            ? "OCR + ACTION"
                            : scene.id === "live"
                              ? "ON-DEVICE ASR"
                              : "ZERO NETWORK"}
                      </span>
                    </div>
                    {renderSceneBody(scene.id, false)}
                  </article>
                );
              })}
            </div>

            {/* Mobile single focused showcase */}
            <div className="lg:hidden">
              <article
                className="overflow-hidden rounded-[18px] border text-left"
                style={{
                  backgroundColor: "var(--bg-panel)",
                  borderColor: "var(--accent-line)",
                  boxShadow: "var(--shadow-hero)",
                }}
              >
                <div
                  className="flex h-[40px] items-center justify-between border-b px-3.5 text-xs"
                  style={{
                    backgroundColor: "var(--bg-elev)",
                    borderColor: "var(--line)",
                    color: "var(--ink-2)",
                  }}
                >
                  <strong style={{ color: "var(--ink)" }}>{activeSceneMeta.label}</strong>
                  <span className="font-mono text-[10.5px]" style={{ color: "var(--accent)" }}>
                    {activeScene === "lens" ? "REAL CAPTURE" : activeSceneMeta.module.replace(" ›", "")}
                  </span>
                </div>
                {renderSceneBody(activeScene, true)}
              </article>
            </div>

            {/* 底部场景切换与遥测条 */}
            <div className="mt-5 flex flex-col items-center justify-between gap-3 sm:flex-row">
              <div
                role="tablist"
                aria-label="核心能力演示切换"
                className="inline-flex max-w-full gap-1 overflow-x-auto rounded-xl border p-1 no-scrollbar"
                style={{ backgroundColor: "var(--bg-elev)", borderColor: "var(--line-strong)" }}
              >
                {SCENES.map((scene) => {
                  const active = scene.id === activeScene;
                  return (
                    <button
                      key={scene.id}
                      type="button"
                      role="tab"
                      aria-selected={active}
                      onClick={() => setActiveScene(scene.id)}
                      className="shrink-0 rounded-lg px-3 py-1.5 text-xs font-medium transition sm:px-3.5 sm:text-[13px]"
                      style={{
                        backgroundColor: active ? "var(--bg-chip)" : "transparent",
                        color: active ? "var(--ink)" : "var(--ink-2)",
                        boxShadow: active ? "inset 0 0 0 1px var(--line-strong)" : "none",
                      }}
                    >
                      {scene.label}
                    </button>
                  );
                })}
              </div>

              <div
                className="inline-flex max-w-full flex-wrap items-center justify-center gap-x-2 gap-y-0.5 rounded-xl border px-3.5 py-2 text-center font-mono text-[11px] sm:text-xs"
                style={{
                  backgroundColor: "var(--bg-elev)",
                  borderColor: "var(--line)",
                  color: "var(--ink-2)",
                }}
              >
                <span className="font-semibold" style={{ color: "var(--green)" }}>
                  {activeSceneMeta.module}
                </span>
                <span>{activeSceneMeta.telemetry}</span>
              </div>
            </div>
          </div>
        </section>

        {/* 克制能力横带 */}
        <div
          className="mt-14 grid grid-cols-2 gap-3 border-y py-5 font-mono text-xs sm:grid-cols-3 lg:flex lg:items-center lg:justify-between"
          style={{ borderColor: "var(--line)", color: "var(--ink-3)" }}
        >
          <span>
            <strong style={{ color: "var(--ink-2)" }}>ML Kit</strong> 离线 OCR
          </span>
          <span>
            <strong style={{ color: "var(--ink-2)" }}>SenseVoice / Moonshine</strong> 端侧语音
          </span>
          <span>
            <strong style={{ color: "var(--ink-2)" }}>Gemini / OpenAI</strong> 自备密钥
          </span>
          <span>
            <strong style={{ color: "var(--ink-2)" }}>Android Keystore</strong> 硬件加密
          </span>
          <span>
            <strong style={{ color: "var(--ink-2)" }}>7 项</strong> 断网生活工具
          </span>
        </div>

        {/* 01 · Screen Lens 可交互沙盒 */}
        <section id="sandbox" className="pt-16 sm:pt-24">
          <div className="font-mono text-xs tracking-widest" style={{ color: "var(--accent)" }}>
            01 / SCREEN LENS
          </div>
          <h2
            className="mt-2.5 text-2xl font-bold tracking-tight sm:text-4xl"
            style={{ color: "var(--ink)" }}
          >
            拖到哪，贴着哪翻译。
          </h2>
          <p className="mt-2.5 max-w-md text-sm leading-relaxed sm:text-[15.5px]" style={{ color: "var(--ink-2)" }}>
            不用截屏切应用。点下面任意一段日文试试吸附译卡，再按住「按住透视原图」对照原文。
          </p>

          <div className="mt-8 grid gap-6 lg:grid-cols-[340px_1fr] lg:items-start lg:gap-10">
            <div className="flex flex-col gap-2.5">
              {SANDBOX_ITEMS.map((item, idx) => {
                const active = sandboxIdx === idx;
                return (
                  <button
                    key={item.step}
                    type="button"
                    onClick={() => setSandboxIdx(idx)}
                    className="w-full rounded-2xl border p-4 text-left transition"
                    style={{
                      backgroundColor: active ? "var(--bg-elev)" : "transparent",
                      borderColor: active ? "var(--accent-line)" : "var(--line)",
                    }}
                  >
                    <div className="font-mono text-[11px]" style={{ color: "var(--accent)" }}>
                      {item.step}
                    </div>
                    <div className="mt-1 text-[15px] font-semibold" style={{ color: "var(--ink)" }}>
                      {item.title}
                    </div>
                    <p className="mt-1 text-[13px] leading-relaxed" style={{ color: "var(--ink-2)" }}>
                      {item.desc}
                    </p>
                  </button>
                );
              })}
            </div>

            <div
              className="overflow-hidden rounded-[18px] border"
              style={{ backgroundColor: "var(--bg-panel)", borderColor: "var(--line-strong)" }}
            >
              <div
                className="flex h-10 items-center justify-between border-b px-4 font-mono text-[11.5px]"
                style={{
                  backgroundColor: "var(--bg-elev)",
                  borderColor: "var(--line)",
                  color: "var(--ink-3)",
                }}
              >
                <span>shibuya-guide.jp/insurance/payment</span>
                <span style={{ color: "var(--accent)" }}>点击段落体验吸附</span>
              </div>

              <div className="p-5 sm:p-6">
                <div className="space-y-2.5">
                  {SANDBOX_ITEMS.map((item, idx) => {
                    const selected = sandboxIdx === idx;
                    const xrayActive = selected && xrayHolding;
                    return (
                      <button
                        key={item.step}
                        type="button"
                        onClick={() => setSandboxIdx(idx)}
                        className="block w-full rounded-xl border-[1.5px] px-3.5 py-2.5 text-left transition"
                        style={{
                          borderColor: selected ? "var(--accent)" : "transparent",
                          borderStyle: xrayActive ? "dashed" : "solid",
                          backgroundColor:
                            selected && !xrayActive ? "var(--accent-soft)" : "transparent",
                        }}
                      >
                        <div
                          className={
                            item.isHeading
                              ? "text-lg font-bold sm:text-xl"
                              : "text-sm leading-relaxed sm:text-[14.5px]"
                          }
                          style={{ color: item.isHeading ? "var(--ink)" : "var(--ink-2)" }}
                        >
                          {item.jp}
                        </div>
                      </button>
                    );
                  })}
                </div>

                {/* 译卡 */}
                <div
                  className="mt-4 rounded-2xl border p-4 transition-all duration-150 sm:p-5"
                  style={{
                    backgroundColor: "var(--bg-elev)",
                    borderColor: "var(--accent-line)",
                    opacity: xrayHolding ? 0.04 : 1,
                    transform: xrayHolding ? "scale(0.99)" : "scale(1)",
                  }}
                >
                  <div className="text-[15px] font-medium leading-relaxed" style={{ color: "var(--ink)" }}>
                    {SANDBOX_ITEMS[sandboxIdx].zh}
                  </div>
                  <div
                    className="mt-3.5 flex flex-wrap items-center justify-between gap-2 border-t pt-3"
                    style={{ borderColor: "var(--line)" }}
                  >
                    <button
                      type="button"
                      onPointerDown={() => setXrayHolding(true)}
                      onPointerUp={() => setXrayHolding(false)}
                      onPointerLeave={() => setXrayHolding(false)}
                      onKeyDown={(e) => {
                        if (e.key === " " || e.key === "Enter") setXrayHolding(true);
                      }}
                      onKeyUp={() => setXrayHolding(false)}
                      className="select-none rounded-lg border px-3 py-1.5 text-xs font-medium transition"
                      style={{
                        backgroundColor: xrayHolding ? "var(--cta-bg)" : "var(--bg-chip)",
                        borderColor: "var(--line-strong)",
                        color: xrayHolding ? "var(--cta-ink)" : "var(--ink)",
                      }}
                    >
                      按住透视原图
                    </button>
                    <span className="font-mono text-[11.5px]" style={{ color: "var(--ink-3)" }}>
                      {SANDBOX_ITEMS[sandboxIdx].meta}
                    </span>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </section>

        {/* 02 · 本机隐私与 6 位家人配对 */}
        <section id="privacy" className="pt-16 sm:pt-24">
          <div className="font-mono text-xs tracking-widest" style={{ color: "var(--accent)" }}>
            02 / LOCAL-FIRST & FAMILY
          </div>
          <h2
            className="mt-2.5 text-2xl font-bold tracking-tight sm:text-4xl"
            style={{ color: "var(--ink)" }}
          >
            密钥留本机，家人零折腾。
          </h2>
          <p className="mt-2.5 max-w-md text-sm leading-relaxed sm:text-[15.5px]" style={{ color: "var(--ink-2)" }}>
            自用直连自己 API Key，给家人装机只需输 6 位口令同步配置。
          </p>

          <div
            className="mt-8 grid overflow-hidden rounded-[18px] border md:grid-cols-2"
            style={{ backgroundColor: "var(--bg-panel)", borderColor: "var(--line-strong)" }}
          >
            <div className="p-6 sm:p-8">
              <h3 className="text-lg font-semibold" style={{ color: "var(--ink)" }}>
                本机硬件保管，不经第三方中转
              </h3>
              <p className="mt-2 text-sm leading-relaxed" style={{ color: "var(--ink-2)" }}>
                API Key 写入 Android Keystore 硬件安全区，请求直接发往你配置的模型端点。无广告、无强制账号墙，录音与拍照默认只留手机本地。
              </p>

              <div className="mt-6 flex items-center gap-2 font-mono text-xs">
                <div
                  className="flex-1 rounded-xl border px-2.5 py-3 text-center"
                  style={{ backgroundColor: "var(--bg-elev)", borderColor: "var(--line)" }}
                >
                  <strong className="block text-[13px]" style={{ color: "var(--ink)" }}>
                    API Key
                  </strong>
                  <span className="mt-0.5 block text-[11px]" style={{ color: "var(--ink-3)" }}>
                    仅存本机
                  </span>
                </div>
                <span style={{ color: "var(--accent)" }}>→</span>
                <div
                  className="flex-1 rounded-xl border px-2.5 py-3 text-center"
                  style={{ backgroundColor: "var(--bg-elev)", borderColor: "var(--line)" }}
                >
                  <strong className="block text-[13px]" style={{ color: "var(--ink)" }}>
                    Keystore
                  </strong>
                  <span className="mt-0.5 block text-[11px]" style={{ color: "var(--ink-3)" }}>
                    硬件加密
                  </span>
                </div>
                <span style={{ color: "var(--accent)" }}>→</span>
                <div
                  className="flex-1 rounded-xl border px-2.5 py-3 text-center"
                  style={{ backgroundColor: "var(--bg-elev)", borderColor: "var(--line)" }}
                >
                  <strong className="block text-[13px]" style={{ color: "var(--ink)" }}>
                    模型端点
                  </strong>
                  <span className="mt-0.5 block text-[11px]" style={{ color: "var(--ink-3)" }}>
                    直连调用
                  </span>
                </div>
              </div>
            </div>

            <div
              className="border-t p-6 sm:p-8 md:border-l md:border-t-0"
              style={{ borderColor: "var(--line)" }}
            >
              <h3 className="text-lg font-semibold" style={{ color: "var(--ink)" }}>
                6 位口令，5 秒帮家人配好模型
              </h3>
              <p className="mt-2 text-sm leading-relaxed" style={{ color: "var(--ink-2)" }}>
                在自托管控制台生成 6 位一次性配对码，家人 App 内输入即可免密同步可用模型配置；遇到 Bug 点一下即带脱敏日志直达后台。
              </p>

              <div
                className="mt-6 flex flex-wrap items-center justify-between gap-3 rounded-xl border px-4 py-3.5"
                style={{ backgroundColor: "var(--bg-elev)", borderColor: "var(--line)" }}
              >
                <div
                  className="font-mono text-2xl font-bold tracking-[0.14em]"
                  style={{ color: "var(--ink)" }}
                >
                  {SAMPLE_CODES[codeIdx]}
                </div>
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={handleCopyCode}
                    className="inline-flex items-center gap-1.5 rounded-lg border px-3 py-1.5 text-xs font-medium transition"
                    style={{
                      backgroundColor: "var(--bg-chip)",
                      borderColor: "var(--line-strong)",
                      color: "var(--ink)",
                    }}
                  >
                    {codeCopied ? <Check className="h-3.5 w-3.5" /> : <Copy className="h-3.5 w-3.5" />}
                    <span>{codeCopied ? "已复制" : "复制"}</span>
                  </button>
                  <button
                    type="button"
                    onClick={() => {
                      setCodeIdx((prev) => (prev + 1) % SAMPLE_CODES.length);
                      setCodeCopied(false);
                    }}
                    aria-label="切换示例配对码"
                    className="inline-flex items-center gap-1 rounded-lg border px-2.5 py-1.5 text-xs font-medium transition"
                    style={{
                      backgroundColor: "var(--bg-chip)",
                      borderColor: "var(--line-strong)",
                      color: "var(--ink-2)",
                    }}
                  >
                    <RefreshCw className="h-3.5 w-3.5" />
                    <span>换一组</span>
                  </button>
                </div>
              </div>
            </div>
          </div>
        </section>

        {/* 最新版本单行条 */}
        <section
          id="release"
          className="mt-16 flex flex-col items-start justify-between gap-3 rounded-2xl border px-5 py-4 sm:mt-20 sm:flex-row sm:items-center"
          style={{ backgroundColor: "var(--bg-elev)", borderColor: "var(--line)" }}
        >
          <div className="flex flex-wrap items-center gap-3 text-sm">
            <span
              className="rounded-md border px-2 py-0.5 font-mono text-xs font-semibold"
              style={{
                backgroundColor: "var(--accent-soft)",
                borderColor: "var(--accent-line)",
                color: "var(--accent)",
              }}
            >
              {latest ? `v${latest.versionName}` : "CHANGELOG"}
            </span>
            <span style={{ color: "var(--ink)" }}>
              {latest?.title && latest.title !== `v${latest.versionName}`
                ? latest.title
                : "持续更新中，完整保留历史版本更新说明"}
            </span>
          </div>
          <Link
            href="/changelog"
            className="shrink-0 font-mono text-xs transition hover:underline sm:text-[13px]"
            style={{ color: "var(--accent)" }}
          >
            {totalReleases > 0 ? `查看全部 ${totalReleases} 个版本 →` : "查看更新日志 →"}
          </Link>
        </section>

        {/* 页脚 CTA */}
        <footer
          className="mt-16 flex flex-col items-start justify-between gap-6 border-t pt-12 sm:mt-20 sm:flex-row sm:items-end"
          style={{ borderColor: "var(--line)" }}
        >
          <div>
            <div className="text-2xl font-bold tracking-tight sm:text-3xl" style={{ color: "var(--ink)" }}>
              把日文变成顺手的日常。
            </div>
            <p className="mt-2 text-xs sm:text-[13px]" style={{ color: "var(--ink-3)" }}>
              微信内无法直接下载时，请点右上角「··· → 在浏览器中打开」。覆盖安装保留全部本地数据。
            </p>
          </div>
          <div className="flex flex-col items-start gap-3 sm:items-end">
            <div className="flex flex-wrap items-center gap-2.5">
              {latest && (
                <a
                  href={latest.downloadPath}
                  className="inline-flex h-10 items-center gap-2 rounded-xl px-4 text-sm font-semibold transition hover:opacity-90"
                  style={{ backgroundColor: "var(--cta-bg)", color: "var(--cta-ink)" }}
                >
                  <Download className="h-4 w-4" />
                  <span>下载 Android 版</span>
                </a>
              )}
              <Link
                href="/faq"
                className="inline-flex h-10 items-center rounded-xl border px-4 text-sm font-medium transition hover:border-[var(--accent-line)]"
                style={{
                  backgroundColor: "var(--bg-elev)",
                  borderColor: "var(--line-strong)",
                  color: "var(--ink-2)",
                }}
              >
                常见问题 FAQ
              </Link>
            </div>
            <div className="font-mono text-[11.5px]" style={{ color: "var(--ink-3)" }}>
              万事屋 Yorozuya · Local-First Android
            </div>
          </div>
        </footer>
      </main>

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
            className="w-full max-w-[320px] rounded-2xl border p-6 text-center shadow-2xl"
            style={{ backgroundColor: "var(--bg-elev)", borderColor: "var(--line-strong)" }}
          >
            <div className="flex items-center justify-between">
              <h2 id="qr-modal-title" className="text-base font-semibold" style={{ color: "var(--ink)" }}>
                手机扫码下载 Android 版
              </h2>
              <button
                type="button"
                onClick={() => setQrOpen(false)}
                aria-label="关闭弹窗"
                className="rounded-full p-1 transition hover:opacity-80"
                style={{ color: "var(--ink-3)" }}
              >
                <X className="h-4 w-4" />
              </button>
            </div>
            {latest && (
              <p className="mt-1 text-left font-mono text-xs" style={{ color: "var(--ink-3)" }}>
                v{latest.versionName} · {formatBytes(latest.sizeBytes)} · 覆盖安装不丢数据
              </p>
            )}
            <div className="mx-auto my-5 inline-block rounded-xl bg-[#F6F2EA] p-2.5">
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
