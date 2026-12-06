import Link from "next/link";
import QRCode from "qrcode";
import {
  Camera,
  Download,
  Languages,
  Mic,
  ShieldCheck,
  Smartphone,
  Sparkles,
  Wrench,
} from "lucide-react";
import { formatBytes } from "@/lib/format";
import { maybeTriggerBackgroundGithubSync } from "@/lib/github-sync";
import { getLatestPublishedRelease, type PublicReleaseDto } from "@/lib/releases";

export const dynamic = "force-dynamic";

async function loadLandingData(): Promise<{
  latest: PublicReleaseDto | null;
  qrDataUrl: string | null;
}> {
  try {
    maybeTriggerBackgroundGithubSync();
    const latest = await getLatestPublishedRelease("stable");
    if (!latest) return { latest: null, qrDataUrl: null };
    const baseUrl = (process.env.NEXT_PUBLIC_APP_URL || "").trim().replace(/\/+$/, "");
    const targetUrl = baseUrl ? `${baseUrl}${latest.downloadPath}` : latest.downloadPath;
    const qrDataUrl = baseUrl
      ? await QRCode.toDataURL(targetUrl, {
          width: 180,
          margin: 1,
          color: { dark: "#141210", light: "#F6F2EA" },
        })
      : null;
    return { latest, qrDataUrl };
  } catch {
    return { latest: null, qrDataUrl: null };
  }
}

export default async function HomePage() {
  const { latest, qrDataUrl } = await loadLandingData();

  return (
    <div className="min-h-screen bg-[#141210] text-[#F4EFE6]">
      {/* 顶栏 */}
      <header className="sticky top-0 z-20 border-b border-[#F4EFE6]/10 bg-[#141210]/90 backdrop-blur">
        <div className="mx-auto flex max-w-5xl items-center justify-between px-5 py-3.5">
          <Link href="/" className="flex items-center gap-3">
            <img
              src="/otter-avatar.jpg"
              alt="万事屋海獭"
              className="h-9 w-9 rounded-full border border-[#D9A773]/40 object-cover"
            />
            <div>
              <div className="text-sm font-semibold tracking-wide text-[#F4EFE6]">
                万事屋 Yorozuya
              </div>
              <div className="text-[11px] text-[#9C9387]">在日生活多模态 AI 随身助手</div>
            </div>
          </Link>

          <nav className="flex items-center gap-4 text-sm text-[#9C9387]">
            <Link href="#features" className="hidden transition hover:text-[#F4EFE6] sm:inline">
              功能一览
            </Link>
            <Link href="/changelog" className="transition hover:text-[#F4EFE6]">
              更新说明
            </Link>
            <Link href="/faq" className="transition hover:text-[#F4EFE6]">
              常见问题
            </Link>
            <Link
              href="/admin"
              className="rounded-lg border border-[#F4EFE6]/15 px-3 py-1.5 text-xs font-medium text-[#F4EFE6] transition hover:border-[#D9A773]/60 hover:text-[#D9A773]"
            >
              控制台
            </Link>
          </nav>
        </div>
      </header>

      <main className="mx-auto max-w-5xl px-5 pb-24 pt-12 sm:pt-16">
        {/* 首屏 Hero */}
        <section className="grid gap-8 lg:grid-cols-[1.25fr_0.75fr] lg:items-center">
          <div>
            <div className="inline-flex items-center gap-2 rounded-full border border-[#D9A773]/30 bg-[#27211B] px-3 py-1 text-xs text-[#D9A773]">
              <Sparkles className="h-3.5 w-3.5" />
              <span>Android 原生 · 本地优先 · 亲友内测分发</span>
            </div>

            <h1 className="mt-5 text-3xl font-semibold leading-tight tracking-tight text-[#F4EFE6] sm:text-5xl">
              把日本生活里难懂的纸、
              <br />
              听不清的话，交给万事屋。
            </h1>

            <p className="mt-4 max-w-xl text-base leading-relaxed text-[#9C9387]">
              拍一下区役所公文、医院处方或餐厅菜单，立刻提炼重点和行动项；开着录音就能离线日语识别与实时双语同传；平时数据默认只留在你手机里，重要记录按需云端备份。
            </p>

            {/* 下载区 */}
            <div className="mt-8 flex flex-wrap items-center gap-3">
              {latest ? (
                <a
                  href={latest.downloadPath}
                  className="inline-flex items-center gap-2.5 rounded-xl bg-[#EFE9DE] px-6 py-3.5 text-sm font-semibold text-[#161412] transition hover:bg-[#F7F2EA]"
                >
                  <Download className="h-4 w-4" />
                  <span>下载 Android APK（v{latest.versionName}）</span>
                </a>
              ) : (
                <span className="inline-flex items-center gap-2 rounded-xl border border-[#F4EFE6]/15 bg-[#1F1C18] px-5 py-3.5 text-sm text-[#9C9387]">
                  <Download className="h-4 w-4" />
                  <span>暂未上传首个 APK，请管理员前往控制台发布</span>
                </span>
              )}

              <Link
                href="/changelog"
                className="inline-flex items-center gap-2 rounded-xl border border-[#F4EFE6]/15 bg-[#1F1C18] px-5 py-3.5 text-sm font-medium text-[#F4EFE6] transition hover:border-[#D9A773]/50"
              >
                更新说明
              </Link>
              <Link
                href="/faq"
                className="inline-flex items-center gap-2 rounded-xl border border-[#F4EFE6]/15 bg-[#1F1C18] px-5 py-3.5 text-sm font-medium text-[#9C9387] transition hover:border-[#D9A773]/50 hover:text-[#F4EFE6]"
              >
                常见问题 FAQ
              </Link>
            </div>

            {latest && (
              <div className="mt-4 flex flex-wrap gap-x-5 gap-y-1.5 text-xs text-[#9C9387]">
                <span>
                  版本：<strong className="text-[#F4EFE6]">v{latest.versionName}</strong> (build{" "}
                  {latest.versionCode})
                </span>
                <span>
                  大小：<strong className="text-[#F4EFE6]">{formatBytes(latest.sizeBytes)}</strong>
                </span>
                <span>系统要求：Android 8.0+ (arm64-v8a)</span>
                <span>
                  更新日期：
                  {new Date(latest.publishedAt).toLocaleDateString("zh-CN", {
                    year: "numeric",
                    month: "2-digit",
                    day: "2-digit",
                  })}
                </span>
              </div>
            )}
          </div>

          {/* 右侧：扫码下载与最新动态卡片 */}
          <div className="rounded-2xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-6">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2.5">
                <Smartphone className="h-4 w-4 text-[#D9A773]" />
                <span className="text-sm font-medium text-[#F4EFE6]">手机扫码直接下载</span>
              </div>
              {latest && (
                <span className="rounded-md bg-[#28241F] px-2 py-0.5 font-mono text-[11px] text-[#88B397]">
                  v{latest.versionName}
                </span>
              )}
            </div>

            <div className="mt-5 flex flex-col items-center rounded-xl border border-[#F4EFE6]/10 bg-[#141210] p-5 text-center">
              {qrDataUrl ? (
                <>
                  <img
                    src={qrDataUrl}
                    alt="下载二维码"
                    className="h-40 w-40 rounded-lg border border-[#F4EFE6]/10 bg-[#F6F2EA] p-1.5"
                  />
                  <p className="mt-3 text-xs text-[#9C9387]">
                    用手机相机或浏览器扫码下载最新安装包
                  </p>
                </>
              ) : (
                <div className="py-6 text-xs text-[#9C9387]">
                  {latest ? "点左侧下载按钮即可获取安装包" : "上传首个版本后将自动生成下载二维码"}
                </div>
              )}
            </div>

            {latest?.changelog && (
              <div className="mt-5 border-t border-[#F4EFE6]/10 pt-4">
                <div className="text-xs font-medium text-[#D9A773]">本次更新亮点</div>
                <p className="mt-2 whitespace-pre-line text-xs leading-relaxed text-[#9C9387] line-clamp-5">
                  {latest.changelog}
                </p>
              </div>
            )}
          </div>
        </section>

        {/* 四大核心场景 */}
        <section id="features" className="mt-20">
          <div className="flex items-end justify-between">
            <div>
              <h2 className="text-xl font-semibold text-[#F4EFE6] sm:text-2xl">
                专为在日高频痛点打造
              </h2>
              <p className="mt-1.5 text-sm text-[#9C9387]">
                不堆噱头，每一项都围绕真实日常场景反复打磨。
              </p>
            </div>
          </div>

          <div className="mt-6 grid gap-4 sm:grid-cols-2">
            {[
              {
                icon: Camera,
                title: "拍照 / 相册多图解读",
                desc: "区役所信件、水电账单、租房合同、处方药袋、日文菜单，拍完自动提炼「核心结论与行动项」并支持继续追问。",
              },
              {
                icon: Mic,
                title: "长录音离线日语识别 + 双语同传",
                desc: "端侧离线语音模型实时出字幕，边录边译，按片防丢落盘，去医院、听说明会或办事不怕漏重点。",
              },
              {
                icon: Languages,
                title: "全屏悬浮翻译（Screen Lens）",
                desc: "看日文网页、点餐 App 或游戏画面，拖拽即译，零切换上下文，支持普通与日语学习对照模式。",
              },
              {
                icon: Wrench,
                title: "便携离线小工具箱",
                desc: "日文出示卡片、税率汇率速算、和历西历换算、五十音速查、租房坪畳换算、应急求助卡，断网也能用。",
              },
            ].map((item) => {
              const Icon = item.icon;
              return (
                <div
                  key={item.title}
                  className="rounded-2xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-5 transition hover:border-[#D9A773]/35"
                >
                  <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#27211B] text-[#D9A773]">
                    <Icon className="h-4 w-4" />
                  </div>
                  <h3 className="mt-4 text-base font-medium text-[#F4EFE6]">{item.title}</h3>
                  <p className="mt-2 text-sm leading-relaxed text-[#9C9387]">{item.desc}</p>
                </div>
              );
            })}
          </div>
        </section>

        {/* 安装指引（防迷路） */}
        <section id="install" className="mt-20">
          <div className="rounded-2xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-6 sm:p-8">
            <div className="flex items-center gap-2.5">
              <ShieldCheck className="h-5 w-5 text-[#88B397]" />
              <h2 className="text-lg font-semibold text-[#F4EFE6]">
                Android 安装与首次上手（3 步搞定）
              </h2>
            </div>

            <div className="mt-6 grid gap-5 sm:grid-cols-3">
              <div className="rounded-xl border border-[#F4EFE6]/10 bg-[#141210] p-4">
                <div className="font-mono text-xs text-[#D9A773]">STEP 01</div>
                <div className="mt-1.5 text-sm font-medium text-[#F4EFE6]">在浏览器下载 APK</div>
                <p className="mt-1.5 text-xs leading-relaxed text-[#9C9387]">
                  如果你是在微信里点开的链接，请先点击右上角「⋯ → 在浏览器中打开」，再点下载按钮。
                </p>
              </div>
              <div className="rounded-xl border border-[#F4EFE6]/10 bg-[#141210] p-4">
                <div className="font-mono text-xs text-[#D9A773]">STEP 02</div>
                <div className="mt-1.5 text-sm font-medium text-[#F4EFE6]">允许安装未知应用</div>
                <p className="mt-1.5 text-xs leading-relaxed text-[#9C9387]">
                  首次安装非应用商店安装包时，按系统弹窗开启一次「允许来自此来源的应用」即可；后续升级支持直接覆盖安装，不丢数据。
                </p>
              </div>
              <div className="rounded-xl border border-[#F4EFE6]/10 bg-[#141210] p-4">
                <div className="font-mono text-xs text-[#D9A773]">STEP 03</div>
                <div className="mt-1.5 text-sm font-medium text-[#F4EFE6]">输入 6 位配对码开箱</div>
                <p className="mt-1.5 text-xs leading-relaxed text-[#9C9387]">
                  打开 App 进入「设置 → 账号与云服务」，输入管理员发给你的 6 位配对码（或邀请码注册），自动配好 AI 模型即可使用。
                </p>
              </div>
            </div>

            <div className="mt-6 rounded-xl border border-[#88B397]/25 bg-[#141210] px-4 py-3 text-xs leading-relaxed text-[#9C9387]">
              <strong className="text-[#88B397]">隐私与存储原则：</strong>
              日常录音、拍照、解读结果默认 100% 保存在你的手机本地，绝不会后台悄悄上传；只有当你手动点击某条记录的「备份到云端」或主动提交「问题反馈」时，才会向云端传输。
            </div>
          </div>
        </section>
      </main>

      <footer className="border-t border-[#F4EFE6]/10 py-8 text-center text-xs text-[#9C9387]">
        万事屋 Yorozuya · 自托管分发与配置服务
      </footer>
    </div>
  );
}
