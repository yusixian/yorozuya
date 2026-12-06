# Yorozuya（万事屋）

<p align="center">
  <img src="docs/brand/yorozuya-promo.png" alt="Yorozuya Showcase" width="100%" />
</p>

<p align="center">
  <strong>简体中文</strong>
  &nbsp;·&nbsp;
  <a href="README.en.md">English</a>
  &nbsp;|&nbsp;
  <a href="https://github.com/yusixian/yorozuya">GitHub 仓库</a>
  &nbsp;·&nbsp;
  <a href="https://github.com/yusixian/yorozuya/releases">Releases 下载</a>
  &nbsp;·&nbsp;
  <a href="https://github.com/yusixian/yorozuya/issues">问题反馈</a>
  &nbsp;·&nbsp;
  <a href="LICENSE">AGPL-3.0 开源协议</a>
</p>

> 面向在日生活场景的多模态 AI 工具箱 —— **BYOK（自带 API Key） · Local-First（本地优先） · 折叠屏原生适配**
>
> 官网：[https://yorozuya.cosine.ren/](https://yorozuya.cosine.ren/)

**Yorozuya（万事屋）** 聚焦在日生活高频痛点——沉浸式屏幕日文翻译、役所公文与账单解读、医院处方与租房合同避坑、长对话录音同传整理，以及日常外出离线小工具。应用默认纯本地运行，无需强制注册账号，API Key 使用 Android Keystore（AES-GCM）硬件级加密存储；同时提供一个可选的自托管分发与同步门户（`apps/portal`），方便个人或亲友小圈子自建使用。

> **关于本项目**：这是一个**个人自用驱动**的开源项目，功能与交互优先服务作者本人的日常需求，随兴趣和实际痛点迭代，不承诺商业级维护节奏。当前主要在阔折叠屏设备（`1:√2` 比例）上开发实测，直板机尚未做充分布局验证；由于 iOS 缺乏跨应用无障碍取词与系统级悬浮球能力，暂无 iOS 端计划。欢迎按需自取或 Fork 自行修改。

---

## 核心功能

### Android 客户端（`apps/android`）

- **沉浸式屏幕翻译 · 浮镜译（Screen Lens）**
  - **优先基于 Android 无障碍精准取词**：直接读取屏幕原生节点文字并自动吸附段落边界，悬浮耳标拖近即锁字、松手即出译卡，几乎零延迟且免去了频繁截屏 OCR 的卡顿与误识。
  - **按需双通道补位**：遇到图片文字、日文漫画或防复制界面时，按需走免弹窗截屏 + 端侧 OCR 补位；默认推荐按需下载 **PP-OCRv5 ONNX 高精度引擎**（日/中/英混排、UI 按钮、暗底小字强召回），未下载前自动无感回退至内置 **ML Kit 轻量引擎**，并支持译卡来源标注（原字 / 识图 / 看图）。
  - **自然对照体验**：端侧离线翻译秒出初稿，AI 模型紧随精校；长按正文透视原图，支持译卡自由缩放、钉住不挡底层操作、慢速日语朗读，以及系统选中文本 `ACTION_PROCESS_TEXT` 零权限直译。
- **长录音稳录与端侧同传（`tools/audio`）**
  - 前台服务保活 + 灵动录音胶囊，每 3–5 分钟自动切片落盘（AAC / WAV 自动降级）并附带 SHA-256 校验。
  - 录音中可一键 **Mark 标重点**，AI 解读时自动对齐重点时间点；支持 Media3 ExoPlayer 多切片无缝倍速回放与断网自动补跑（WorkManager）。
  - 集成 `sherpa-onnx` 端侧离线日语语音识别（SenseVoice / Moonshine / Zipformer + Silero VAD）与实时双语字幕。
- **多图图文解读（`tools/vision`）**
  - 相机连拍、相册多选与系统 Share Intent 直接接管，端侧自动修正 EXIF 方向并按档压缩。
  - 内置役所公文、医嘱药袋、租房合同、餐厅菜单等场景预设，流式输出并置顶「核心结论与行动项」，支持附带初始原图的多轮追问与切换模型重跑。
- **在日便携离线小工具（`tools/pocket`）**
  - 内置大字亮屏沟通卡（忌口/便利店/日常）、个人片假名地址卡、JPY/CNY/USD 汇率与含税/免税计算器、和历换算、五十音速查、坪畳与衣物鞋码换算、应急求助电话等离线工具，也支持让 AI 生成自定义小工具。
- **BYOK 多协议与折叠屏适配**
  - 同时支持 **Gemini 原生** 与 **OpenAI 兼容** 双协议（SSE 流式输出、模型列表拉取、请求日志自动脱敏）。
  - 适配折叠屏展开双栏、Tabletop 半折态与可拖拽分栏，提供暗色 **Yoru-Kissa（夜喫茶）** 与亮色 **Kinari-Washi（生成和纸）** 双主题。

### 自托管分发与云端门户（`apps/portal`，可选）

- 基于 **Next.js 15 + React 19 + PostgreSQL + Drizzle ORM + Better Auth** 构建，支持 Docker Compose 一键部署。
- 提供产品介绍页、更新日志、FAQ、APK 滚动分发与 GitHub Releases 同步、S3/Cloudflare R2（或本地目录）存储、6 位配对码免密登录、服务端加密 AI 配置下发、云端备份及问题反馈后台。

---

## 仓库结构

```text
yorozuya/
├── packages/
│   └── spec/                   # 跨端唯一事实源（SSOT）
│       ├── schemas/            # JSON Schema (draft 2020-12): provider / prompt / record / screen-lens / pocket-tool
│       ├── presets/            # prompts.json（构建时自动同步至 Android 资产，勿手工复制）
│       └── fixtures/           # 虚构且脱敏的日本生活示例数据
├── apps/
│   ├── android/                # Android 原生应用（Kotlin + Jetpack Compose）
│   │   └── app/src/main/java/dev/yorozuya/app/
│   │       ├── core/           # ai / cloud / data / di / model / security / spec / speech / theme / translate / update / work
│   │       ├── tools/          # audio / lens / pocket / vision
│   │       └── ui/             # adaptive / components / detail / settings
│   └── portal/                 # 可选自托管 Web 门户与后端 API（Next.js 15 + PostgreSQL）
├── docs/                       # 品牌资源与阶段性设计文档
├── CONTRIBUTING.md             # 贡献者指南
└── AGENTS.md                   # 仓库工程规范
```

---

## 技术栈

| 模块 | 主要技术 |
| --- | --- |
| **Android** | Kotlin 2.1、Jetpack Compose (BOM 2025.04)、Room、DataStore、WorkManager、OkHttp + SSE、Media3 ExoPlayer、ONNX Runtime (PP-OCRv5)、ML Kit (OCR & Translate)、`sherpa-onnx`、`androidx.window` |
| **Portal** | Next.js 15、React 19、TypeScript 5、Tailwind CSS v4、Drizzle ORM、PostgreSQL、Better Auth、AWS S3 SDK (兼容 Cloudflare R2) |
| **Spec** | JSON Schema (draft 2020-12) |

---

## 快速开始

### 1. 构建与运行 Android 应用

**环境要求**：JDK 17+、Android SDK（`compileSdk = 35`、`minSdk = 26`）、Android Studio 或命令行 Gradle。

```bash
cd apps/android

# 运行单元测试
./gradlew testDebugUnitTest

# 构建 Debug APK（首次构建会自动从 GitHub Releases 下载 sherpa-onnx AAR 至 app/libs/）
./gradlew assembleDebug
```

生成的 APK 位于 `apps/android/app/build/outputs/apk/debug/`。

#### 可选配置（本地，不入库）

- **预置云端门户地址**：可在 `apps/android/local.properties` 中添加 `yorozuya.cloudBaseUrl=https://your-portal.example.com`，或通过环境变量 `YOROZUYA_CLOUD_BASE_URL` 注入。
- **Release 签名**：通过 `apps/android/keystore.properties`（`storeFile` / `storePassword` / `keyAlias` / `keyPassword`）或环境变量 `YOROZUYA_KEYSTORE_PATH`、`YOROZUYA_KEYSTORE_PASSWORD`、`YOROZUYA_KEY_ALIAS`、`YOROZUYA_KEY_PASSWORD` 配置。

### 2. 本地运行自托管门户（可选）

**环境要求**：Node.js 20+、`pnpm`、PostgreSQL 16+（或 Docker）。

```bash
cd apps/portal
cp .env.example .env
# 按注释填写 DATABASE_URL、BETTER_AUTH_SECRET、CONFIG_ENCRYPTION_KEY 等配置

pnpm install
pnpm dev
```

也可直接使用 [apps/portal/compose.yaml](apps/portal/compose.yaml) 启动 PostgreSQL + Portal 容器。

```bash
# 类型检查与核心单测
pnpm typecheck
pnpm test
```

---

## 隐私、安全与免责说明

- **本地优先**：默认无需连接任何后端；API Key 仅保存在本机 Android Keystore（AES-GCM），请求日志与崩溃诊断在展示和导出前均会脱敏。
- **第三方公开接口**：端侧日语朗读兜底（`JapaneseTtsPlayer.kt`）及汇率查询（`FxRateRepository.kt`）调用了部分公开第三方接口，本项目仅供个人学习与自用参考，不保证外部接口长期可用性，亦请遵守对应服务条款。
- **脱敏数据**：仓库内所有示例文本、地址卡、演示素材与单测夹具均为虚构场景。

---

## 致谢

- [ArtiDeck](https://artideck.dev/) — 开发过程中的交互原型与视觉决策预览工作流。
- [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) — 端侧离线语音识别与 VAD 引擎支持。

## 参与贡献

欢迎在 [GitHub Issues](https://github.com/yusixian/yorozuya/issues) 反馈问题、提出新场景，或直接向 [yusixian/yorozuya](https://github.com/yusixian/yorozuya) 发起 PR！开始前请阅读 [CONTRIBUTING.md](CONTRIBUTING.md) 了解架构边界、SSOT 约定与提交流程。

## 支持项目

如果 **Yorozuya** 对你的在日生活或开发有所启发，欢迎前往 [GitHub 仓库](https://github.com/yusixian/yorozuya) 点个 ⭐ Star 支持；也可以在 [爱发电（Afdian）](https://afdian.com/a/cosyu) 请作者喝杯咖啡，感谢每一份鼓励！

## 许可证

本项目采用 **GNU Affero General Public License v3.0（[AGPL-3.0](LICENSE)）** 开源协议：

- 允许自由使用、学习、修改与二次分发；
- 若你修改本项目代码并对外分发，或修改服务端（如 `apps/portal`）对外提供网络服务，须以相同 AGPL-3.0 协议公开对应修改后的完整源代码，并保留原始版权与许可声明。
