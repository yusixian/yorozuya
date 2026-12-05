# Phase 1（Android MVP）目标与验收清单

> 本文档是 `yorozuya`（万事屋）Phase 1 Android 原生 MVP 的执行蓝图与验收契约，配合 [AGENTS.md](../AGENTS.md) 共同作为开发、PR 评审与自动化验收的唯一依据。

## 总目标（Definition of Done）

完成 `yorozuya` Phase 1 Android 原生 MVP（Kotlin + Jetpack Compose + Material 3），达到**可直接安装 Debug APK、填入 BYOK API Key 后完整体验日本生活多模态核心流程**的可用状态：

1. **本地工具链与折叠屏模拟器闭环（M0）**：具备可复现的 Gradle Wrapper 构建环境与折叠屏模拟器（支持外屏/展开/横屏切换）。
2. **SSOT + 核心底座 + 折叠屏三态外壳 + BYOK 配置中心（M1）**：补齐 `packages/spec/` 字段缺口，落地 Room + DataStore + Keystore 容错 + 折叠屏三态（Compact / Medium / Expanded）+ 密度/字号/昼夜设置 + 多 Provider 配置中心（优先 OpenAI 兼容含 `/v1/models` 拉取与测活）+ 内置/自定义 Prompt 管理。
3. **AI 流式引擎 + 多图图文解读闭环（M2）**：优先打通 OpenAI 兼容协议，同时支持 Gemini 原生协议；实现连拍/相册多选/Share Intent、EXIF 方向修正与智能压缩、流式 Markdown 渲染、多轮追问、换 Provider/换 Prompt 重跑，并通过本地 MockWebServer 集成测试覆盖正常流式、断网、502/超时落盘与重试。
4. **后台长时稳录闭环 + Tabletop 半折态（M3）**：前台服务后台稳录、M4A（16kHz Mono 32kbps）每 3~5 分钟自动切片落盘 + SHA-256 校验、Mark 标重点时间戳注入、停止后仅保存/立即解读、单片缓存与失败单片重试、WorkManager 断网自动补跑、Media3 ExoPlayer 多切片倍速回放、半折 Tabletop 布局适配。

---

## 已定稿架构与产品决策

| 决策项 | 定稿结论 |
| --- | --- |
| AI 协议优先级 | **优先打通 OpenAI 兼容协议**（自定义 Base URL、`/v1/models` 拉取或手填模型、自定义 Header、一键测活、多 Provider 快速切换与换源重跑），同时支持 **Gemini 原生协议** |
| 断网与不稳定兜底 | 录音切片与拍照原图永远**先本地落盘**（UUIDv7 + SHA-256），接口失败/断网零丢失；支持手动重试、切备用 Provider 重跑与 WorkManager 断网恢复补跑 |
| 音频处理与触发时机 | 每 3~5 分钟自动切一片 M4A 落盘；停止后弹窗选「仅保存 / 立即解读」；点「立即解读」后逐片处理并缓存每片结果，失败只重试失败片；OpenAI 兼容同时支持 `input_audio` 直传与 `/v1/audio/transcriptions` 两段式可选 |
| Mark 标重点 | 录音中一键打点记录 `offsetMs` 与可选备注；解读时将 Mark 时间点注入 Prompt，要求模型置顶展开对应时段 |
| 多图策略 | 2~8 张图作为独立 `MediaItem` 存盘，端侧自动 EXIF 修正 + 压缩（默认长边 ≤ 2048px JPEG 85%，合同/药袋小字模式可选 2560px），以多图数组打包进同一次请求（不硬拼大图） |
| Prompt 预设 | 内置 6 套源自 `packages/spec/presets/prompts.json`（SSOT）；支持 App 内基于内置预设复制编辑或新建自定义预设（存本地 Room），并支持单次临时补充提问与换预设重跑 |
| 依赖注入与存储 | 轻量显式 `AppContainer`（挂在 `YorozuyaApplication`，不上 Hilt）+ Room + KSP + DataStore + Android Keystore AES-GCM（捕获 `AEADBadTagException` / `KeyStoreException` 优雅降级） |
| 折叠屏与视觉规范 | 真实比例断点：Compact（`<600dp`）、Medium（`600–839dp` 双栏）、Expanded（`≥840dp` 三栏）；Edge-to-Edge 安全区、48dp 最小触控热区、字号 ≥11sp；默认高密（Compact），设置页支持密度（高密/适中/宽松）、字号缩放（90%~130%）与昼夜主题（深夜咖啡默认 / 生成和纸） |
| 测试策略 | 前期所有协议流式、断网、502、切源重跑均通过本地 MockWebServer / Mock 测试全链路验通；待 M0–M3 完善后再用真实 BYOK Token 实测细调 |

---

## 里程碑拆解与验收标准

### M0 · 本地工具链与折叠屏模拟器闭环

- [x] 本机安装 `openjdk@17`、`gradle`、`android-commandlinetools`、Android 35 SDK（`platforms;android-35`、`build-tools;35.0.0`、`emulator`、`system-images;android-35;google_apis;arm64-v8a`）
- [x] 创建折叠屏模拟器 AVD（`Yorozuya_Foldable_API35`，支持外屏/展开/横屏切换）
- [x] 为 `apps/android/` 生成并提交 Gradle Wrapper（`gradlew`、`gradlew.bat`、`gradle/wrapper/`），配置本地 `local.properties`（已 gitignore）
- [x] 验证 `syncSpecPrompts` 任务将 `packages/spec/presets/prompts.json` 自动打包进生成 assets
- [x] `./gradlew assembleDebug` 零报错产出 Debug APK，并在折叠屏模拟器安装冷启动成功、无崩溃

### M1 · SSOT 补齐 + 核心底座 + 折叠屏三态外壳 + BYOK 配置中心

- [x] 更新 `packages/spec/schemas/record.schema.json`：补充 `status`（`recording` / `pending` / `processing` / `ready` / `partial_error` / `error`）、`marks`（`id`, `offsetMs`, `label`, `createdAt`）、`mediaItems` 的 `chunkStatus` 与 `chunkTranscript`
- [x] 更新 `packages/spec/schemas/provider.schema.json`：补充 `capabilities.stt`、`audioMode`（`native_inline` / `openai_input_audio` / `openai_stt_two_stage`）与 `sttModel` 可选字段
- [x] 同步更新 `packages/spec/fixtures/sample-records.json`、`SpecModels.kt` 及 JSON 反序列化单元测试
- [x] 扩展 `AiClient.kt` 的 `AiRequest` 支持多轮 `history` 上下文、超时/取消与连通性测活/模型列表拉取接口
- [x] 接入核心依赖（Room + KSP、DataStore、WindowSizeClass / `androidx.window`、WorkManager、Media3 ExoPlayer、Coil、Markdown 渲染库、MockWebServer）
- [x] 落地 `YorozuyaApplication` + 显式 `AppContainer`、Room 数据库（Records / MediaItems / Marks / Analyses / FollowUps / ProviderProfiles / CustomPromptPresets）、DataStore 偏好存储与 `KeystoreSecretStore` 异常兜底
- [x] 补齐 `AndroidManifest.xml` 权限（含 `POST_NOTIFICATIONS`）、`FileProvider` 与配置变更保活策略
- [x] 实现折叠屏三态自适应主框架（Compact 单栏 + 底部大拇指悬浮双键 / Medium 左列表右详情双栏 / Expanded 64dp Rail + 列表 + 对照三栏），落实 Edge-to-Edge、48dp 触控热区、字号 ≥11sp 与双主题
- [x] 实现设置页：UI 密度（高密/适中/宽松）、全局字号缩放（90%~130%）、昼夜主题切换、多 Provider 管理（增删改、自定义 Base URL、拉取 `/v1/models` 或手填模型、自定义 Header、测活、设默认）与 Prompt 预设管理（内置 6 套只读/复制 + 自定义增删改）
- [x] **验收**：`./gradlew testDebugUnitTest assembleDebug` 全绿；模拟器实测外屏/展开/横屏三态与设置页各项持久化

### M2 · OpenAI 兼容 + Gemini 原生流式引擎 & 多图图文解读闭环

- [ ] 完整实现 `OpenAiCompatibleClient`：
  - [ ] `GET /v1/models` 模型列表拉取与连通性测活
  - [ ] `POST /v1/chat/completions`（`stream: true`）多图 `image_url`（Base64）、多轮 `history` 追问与 SSE 流式增量解析
  - [ ] 支持 `input_audio` 直传与 `/v1/audio/transcriptions` + Chat 两段式音频管线
- [ ] 完整实现 `GeminiNativeClient`：
  - [ ] 模型列表/连通性测活
  - [ ] `streamGenerateContent?alt=sse` 多图/音频 `inlineData`、多轮追问与 SSE 解析
- [ ] 实现 `tools/vision` 多图图文闭环：
  - [ ] 相机连拍 + 系统相册多选（2~8 张独立 `MediaItem`，UUIDv7 + SHA-256 落盘）
  - [ ] Android `ACTION_SEND` / `ACTION_SEND_MULTIPLE` Share Intent 接管
  - [ ] 端侧 EXIF 方向修正 + 智能压缩（默认 2048px JPEG 85%，小字高清档 2560px）
  - [ ] 仅保存 / 立即解读、流式 Markdown 渲染（置顶 `## 核心结论与行动项` 高亮卡片）、多轮追问
  - [ ] 支持一键切换备用 Provider 重跑、换 Prompt 预设重跑、临时补充提问及系统 Share Sheet 导出
  - [ ] 折叠屏 Medium / Expanded 下支持原图翻页缩放与解读结论左右对照
- [ ] 编写 MockWebServer 集成测试：覆盖 OpenAI 兼容 & Gemini 原生流式输出、断网/超时/502 保留原图、切源重跑与多轮追问
- [ ] **验收**：`./gradlew testDebugUnitTest assembleDebug` 全绿；模拟器实测多图导入、Mock 流式解读、对照视图、追问与失败重试

### M3 · 后台长时稳录闭环 + Tabletop 半折态

- [ ] 实现 `AudioRecordingService`（`FOREGROUND_SERVICE_MICROPHONE`）+ 通知栏常驻控制（暂停/继续/标重点/停止）
- [ ] 实现 M4A（16kHz, Mono, 32kbps）每 3~5 分钟自动无缝切片落盘 + SHA-256 校验，折叠/旋转/切后台不中断录音
- [ ] 实现录音中一键 **Mark 标重点**（记录精确 `offsetMs` 与可选短备注），解读时自动将 Mark 时间点注入 Prompt
- [ ] 停止录音后支持「仅保存 / 立即解读」；多切片采用「逐片处理并缓存 `chunkTranscript` + 全局汇总流式输出」，失败单片支持单独重试或切 Provider 补跑
- [ ] 接入 `WorkManager` 断网恢复自动补跑队列（待处理/部分失败记录在网络恢复后可自动续跑）
- [ ] 接入 `Media3 ExoPlayer` 实现多切片无缝拼接播放与倍速控制（0.75x / 1.0x / 1.25x / 1.5x / 2.0x），支持点击 Mark 时间点跳转
- [ ] 基于 `androidx.window` 适配录音态半折 **Tabletop Mode** 布局（上半屏状态与实时 Mark 列表，下半屏大触控区操作键）
- [ ] 编写单元测试：覆盖切片状态机、Mark 注入、单片重试与多切片汇总编排
- [ ] **验收**：`./gradlew testDebugUnitTest assembleDebug` 全绿；模拟器实测录音→自动切片→打 Mark→切后台/折叠保活→仅保存/倍速回放→Mock 解读汇总

---

## Non-Goals（Phase 1 明确不做）

- 不实现 Phase 2 的 Cloudflare Workers / D1 / R2 多端云同步与网页只读分享页（Phase 1 分享走系统 Share Sheet）。
- 不实现音频实时波形图或卡拉 OK 逐字同步高亮。
- 不实现 SwiftUI 端（`apps/apple`）。
- 严禁在代码、注释、文档、Schema、Fixture 或提交信息中出现真实 API Key、个人域名、隐私信息或外部参考仓库名称。

---

## GitHub Issue & PR 协作流程

- 仓库：`yusixian/yorozuya`（Private）
- Issue 组织：1 个总览 Tracking Issue + 4 个里程碑子 Issue（M0 / M1 / M2 / M3）。
- 分支与 PR 纪律：
  - 每个里程碑从最新 `main` 拉取独立分支（`chore/m0-android-toolchain`、`feat/m1-core-foldable-byok`、`feat/m2-ai-vision-loop`、`feat/m3-audio-recording-loop`）。
  - 提交遵循 Angular Commit 规范，PR 描述关联 `Closes #<issue>` 并附带测试输出与折叠屏模拟器实测截图。
  - 每个里程碑自检通过（编译 + 单测 + 模拟器验证通过）后自动 Squash Merge 进 `main`，再开启下一里程碑。
