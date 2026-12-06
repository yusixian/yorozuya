import Link from "next/link";
import { ArrowLeft, HelpCircle } from "lucide-react";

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
    a: "不强制登录——不登录也可以纯本地使用全部离线工具、录音、拍照，或自己填写 BYOK API Key。但如果你是亲友内测用户，在「设置 → 云端与反馈」输入管理员发给你的 6 位配对码（30 分钟有效、用完即废），就能免输密码一键登录，自动同步管理员为你配好的 AI 模型，开箱即用。",
  },
  {
    q: "我的拍照原图、录音和记录会悄悄上传到服务器吗？",
    a: "绝不会。万事屋坚持 Local-First（本地优先）：日常所有照片、录音和历史记录默认 100% 只保存在你自己的手机里。只有当你手动点击某条重要记录的「备份到云端」，或主动提交「问题反馈」勾选附带截图/日志时，对应内容才会传输到云端。",
  },
  {
    q: "为什么旧版本的 APK 不能下载了？",
    a: "由于万事屋内置了原生离线推理运行时，单个安装包体积约 40~80MB。为避免占用过多云端存储，服务器采用滚动保留策略——仅保留最新几个稳定版本的安装包文件，但所有历史版本的更新说明都会完整保留在「更新说明」页面。",
  },
  {
    q: "遇到 AI 解读报错、闪退或界面异常怎么反馈最方便？",
    a: "在 App 内进入「设置 → 云端与反馈 → 填写并发送反馈」（或在「关于与更新 → 反馈 Bug」），选一个分类、写一句话并可选附带截图点发送即可。App 会自动打包脱敏后的版本号、设备型号、崩溃堆栈与最近请求状态（绝不含明文 API Key 和私密记录），开发者在后台立刻能看到并定位。",
  },
  {
    q: "离线日语语音识别和屏幕翻译怎么打开？",
    a: "离线语音字幕：进入「设置 → 离线语音字幕」，按需下载一次端侧日语模型（推荐 SenseVoice 或 Moonshine-JA），之后没网也能实时转写。\n屏幕悬浮翻译：在顶部「工具」Tab 打开「屏幕翻译」，按页面指引授予悬浮窗与无障碍/截屏权限后，可在任意 App 画面上拖拽选区翻译。",
  },
];

export default function FaqPage() {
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
          <Link
            href="/changelog"
            className="text-xs text-[#D9A773] transition hover:underline"
          >
            查看更新说明 →
          </Link>
        </div>

        <div className="mt-6 flex items-center gap-3">
          <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-[#27211B] text-[#D9A773]">
            <HelpCircle className="h-5 w-5" />
          </div>
          <div>
            <h1 className="text-2xl font-semibold text-[#F4EFE6]">常见问题与使用指南（FAQ）</h1>
            <p className="mt-0.5 text-sm text-[#9C9387]">
              安装升级、配对登录、隐私存储与排障速查。
            </p>
          </div>
        </div>

        <div className="mt-8 space-y-4">
          {FAQ_ITEMS.map((item, idx) => (
            <details
              key={item.q}
              open={idx < 3}
              className="group rounded-2xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-5"
            >
              <summary className="cursor-pointer list-none text-sm font-semibold text-[#F4EFE6] flex items-center justify-between gap-4">
                <span>
                  <span className="mr-2 font-mono text-xs text-[#D9A773]">
                    Q{String(idx + 1).padStart(2, "0")}
                  </span>
                  {item.q}
                </span>
                <span className="text-xs text-[#9C9387] transition group-open:rotate-180">▼</span>
              </summary>
              <p className="mt-3.5 whitespace-pre-line border-t border-[#F4EFE6]/10 pt-3.5 text-sm leading-relaxed text-[#D8D1C5]">
                {item.a}
              </p>
            </details>
          ))}
        </div>
      </div>
    </div>
  );
}
