import Link from "next/link";
import { ArrowRight, ChevronDown } from "lucide-react";
import { GITHUB_ISSUES_URL, GITHUB_REPO_URL } from "@/lib/links";
import { getLatestPublishedRelease } from "@/lib/releases";
import { GithubMark } from "@/components/GithubMark";
import { PortalNav } from "@/components/PortalNav";

export const dynamic = "force-dynamic";

const FAQ_ITEMS = [
  {
    q: "微信里点开官网下载没反应，或者系统拦截安装怎么办？",
    a: "微信内置浏览器会拦截直接下载 APK。请点击微信右上角「⋯ → 在浏览器中打开」（如 Chrome / 系统浏览器），下载完成后点击安装包；首次安装非应用商店来源应用时，按系统提示开启一次「允许来自此来源的应用」即可。",
  },
  {
    q: "更新新版本会丢失我之前的录音、照片和记录吗？",
    a: "不会。只要直接覆盖安装（不要先卸载旧版），你手机里的所有录音、拍照、解读记录、离线语音模型和自定义预设都会完整保留。平时也可以直接在 App 里点「设置 → 关于与更新 → 检查更新」在线断点续传升级。",
  },
  {
    q: "必须登录账号才能用吗？6 位配对码是什么？",
    a: "不强制登录——不登录也可以纯本地使用全部离线工具、录音、拍照，或自己填写 BYOK API Key。如果你是亲友用户，在「设置 → 云端与反馈」输入管理员发给你的 6 位配对码（30 分钟有效、用完即废），就能免输密码一键登录，自动同步可用 AI 模型。",
  },
  {
    q: "我的拍照原图、录音和记录会悄悄上传到服务器吗？",
    a: "绝不会。万事屋坚持 Local-First（本地优先）：日常所有照片、录音和历史记录默认 100% 只保存在你的手机里，API Key 写入 Android Keystore 硬件加密区。只有当你手动提交「问题反馈」并勾选附带截图/日志时，对应内容才会脱敏传输。",
  },
  {
    q: "为什么旧版本的 APK 不能下载了？",
    a: "万事屋内置了原生离线推理运行时，单个安装包体积约 80~130 MB。为节省云端存储，服务器采用滚动保留策略——仅保留最新几个稳定版本的安装包文件，但所有历史版本的更新说明都会完整保留在更新日志页。",
  },
  {
    q: "遇到 AI 解读报错、闪退或界面异常怎么反馈最方便？",
    a: "在 App 内进入「设置 → 云端与反馈 → 填写并发送反馈」（或在「关于与更新 → 反馈 Bug」），选分类、写一句话并可选附带截图点发送即可。App 会自动打包脱敏后的版本号、设备型号与最近状态（绝不含明文 API Key）。",
  },
  {
    q: "离线日语语音识别和贴边吸附翻译怎么打开？",
    a: "离线语音字幕：进入「设置 → 离线语音字幕」，按需下载一次端侧日语模型（推荐 SenseVoice 或 Moonshine-JA），之后没网也能实时转写。\n贴边吸附翻译（Screen Lens）：在「工具」页打开「屏幕翻译」，按指引授予悬浮窗与截屏权限后，拖拽海獭悬浮球靠近任意日文段落即可吸附翻译、按住透视原图。",
  },
];

export default async function FaqPage() {
  const latest = await getLatestPublishedRelease("stable").catch(() => null);

  return (
    <div className="min-h-screen">
      <PortalNav
        active="faq"
        downloadHref={latest?.downloadPath ?? null}
        latestVersion={latest?.versionName ?? null}
      />

      <main className="mx-auto max-w-3xl px-4 pb-24 pt-10 sm:px-8 sm:pt-14">
        <div className="border-b pb-7" style={{ borderColor: "var(--line)" }}>
          <h1
            className="text-2xl font-bold tracking-tight sm:text-4xl"
            style={{ color: "var(--ink)" }}
          >
            常见问题与使用指南
          </h1>
          <p className="mt-2 text-sm leading-relaxed" style={{ color: "var(--ink-2)" }}>
            安装覆盖升级、本地隐私边界、离线语音与排障速查。
          </p>
        </div>

        <div className="mt-8 space-y-3">
          {FAQ_ITEMS.map((item, idx) => (
            <details
              key={item.q}
              open={idx < 2}
              className="faq-item group rounded-2xl border p-5"
            >
              <summary className="flex cursor-pointer list-none items-center justify-between gap-4 text-[14.5px] font-semibold">
                <span style={{ color: "var(--ink)" }}>
                  <span className="mr-2.5 font-mono text-xs" style={{ color: "var(--accent)" }}>
                    {String(idx + 1).padStart(2, "0")}
                  </span>
                  {item.q}
                </span>
                <ChevronDown
                  className="h-4 w-4 shrink-0 transition-transform duration-200 group-open:rotate-180"
                  style={{ color: "var(--ink-3)" }}
                />
              </summary>
              <p
                className="mt-4 whitespace-pre-line border-t pt-4 text-sm leading-relaxed"
                style={{ borderColor: "var(--line)", color: "var(--ink-2)" }}
              >
                {item.a}
              </p>
            </details>
          ))}
        </div>

        <div
          className="mt-10 flex flex-wrap items-center justify-between gap-4 rounded-2xl border px-5 py-4"
          style={{ backgroundColor: "var(--bg-elev)", borderColor: "var(--line)" }}
        >
          <span className="text-sm" style={{ color: "var(--ink-2)" }}>
            开源代码、历史版本与问题反馈
          </span>
          <div className="flex flex-wrap items-center gap-4">
            <a
              href={GITHUB_REPO_URL}
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex items-center gap-1.5 font-mono text-xs font-medium hover:underline"
              style={{ color: "var(--ink-2)" }}
            >
              <GithubMark className="h-3.5 w-3.5" />
              <span>GitHub 仓库 ↗</span>
            </a>
            <a
              href={GITHUB_ISSUES_URL}
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex items-center gap-1 font-mono text-xs font-medium hover:underline"
              style={{ color: "var(--ink-2)" }}
            >
              <span>提 Issue ↗</span>
            </a>
            <Link
              href="/changelog"
              className="inline-flex items-center gap-1.5 font-mono text-xs font-medium hover:underline"
              style={{ color: "var(--accent)" }}
            >
              <span>查看完整更新日志</span>
              <ArrowRight className="h-3.5 w-3.5" />
            </Link>
          </div>
        </div>
      </main>
    </div>
  );
}
