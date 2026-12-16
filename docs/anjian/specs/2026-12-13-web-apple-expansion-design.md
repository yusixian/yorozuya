# Yorozuya 多端扩展设计文档：Web + Apple（iOS / macOS）与端到端加密同步

> 状态：Approved ｜ 日期：2026-12-13 ｜ 评审制品：`document/web-ios-expansion`（`.anjian/artifacts/document/web-ios-expansion/doc.xml`）

## 1. 背景与目标（Context & Goals）

Yorozuya 目前已在 Android（`apps/android`）跑通在日生活 AI 工具闭环，并由 `packages/spec/`（9 份 JSON Schema + `presets/prompts.json`）与 `apps/portal/`（Next.js 15 + PostgreSQL + Better Auth + S3/R2）提供跨端契约与可选云端基座。本次扩展的目标是将 Yorozuya 升级为四端协同体系（Android / Web / iOS / macOS），且**首版即达到日常主力可用的扎实完善程度**。

### Goals
1. **跨端底座与 E2EE 同步**：新增 `packages/core`（TS 共享层）与 `packages/spec/fixtures/e2ee-test-vectors.json` 三端互验向量；在 `apps/portal` 新增 E2EE 增量同步 API（`/api/v1/sync/*`）、流式 AI 代理（`/api/v1/ai/proxy`）与 CORS 白名单；给 `apps/android` 补齐 E2EE 同步客户端。
2. **纯前端 Web 工作台（`apps/web`）**：基于 Vite + React 19 + TanStack Router + TanStack Query + Tailwind v4 + IndexedDB（Dexie）打造纯客户端 SPA/PWA，不混入任何前端服务端代码；首版提供 Vision 双栏解读、Ask 万事问、Records/Omnibook、Vault 证件夹与地址夹、全套 Pocket 离线小工具、Audio 导入回放及 E2EE 自动同步。
3. **Apple 原生双端（`apps/apple`：iOS 18+ & macOS 15+）**：基于 Swift 6 严格并发 + SwiftUI + Tuist 共享 `YorozuyaCore`；按平台能力务实裁剪（iOS 砍掉跨应用无障碍取词与全局悬浮球，改用 Share Extension / Shortcuts + Apple `Vision.framework` OCR，录音支持后台分片与 Live Activity；macOS 补齐 `MenuBarExtra`、全局快捷键区域截屏 Vision OCR 悬浮译卡，以及 Sparkle 2 + `appcast.xml` + GitHub Actions CI 自动发版流水线）。
4. **隐私与零心智操作兼顾**：Ask 问答、Records、个人片假名地址夹、Vault 证件夹与重要文件附件全部客户端 `AES-256-GCM` 端到端加密后上传；日常免输密码自动同步，新设备通过扫码 + ECDH P-256 临时密钥交换无痛转移主密钥，Apple 端支持可选 iCloud Keychain 互通。
5. **因地制宜的 UI/UX 调性**：保留「Yoru-Kissa（夜喫茶）」与「Kinari-Washi（生成和纸）」双主题品牌色彩基因与核心结论置顶的信息架构，iOS/macOS 遵循 Apple HIG 原生材质与交互，Web 遵循高效桌面工作台布局。

### Non-Goals & Anti-Goals
- **Non-Goal**：不在 iOS 上尝试通过私有 API、画中画或持续录屏强行复刻 Android 跨应用悬浮球取词。
- **Non-Goal**：本次不重构或迁移现有 `apps/portal` 的 Next.js 官网与后台（后续文档站另用 Fumadocs）。
- **Non-Goal**：首版不做多人实时协同编辑（CRDT），采用个人多设备 `serverSeq` 增量拉推（Last-Write-Wins + Tombstone）。
- **Anti-Goal**：严禁将地址夹、Vault 证件号、证件原图以明文写入 Portal 数据库或对象存储；严禁破坏「不登录纯本地 BYOK 离线可用」承诺；严禁手工复制静态 `prompts.json` 破坏 SSOT。

---

## 2. 已锁定决策（Settled Decisions）

| 决策项 | 结论 |
| --- | --- |
| **SSOT 唯一事实源** | `packages/spec/` 为所有模型与内置 Prompt 唯一事实源，构建时同步至 Web 与 Apple 端 |
| **Apple 端技术栈** | SwiftUI 原生（Swift 6 + Tuist），一次覆盖 iOS 18+ 与 macOS 15+，共享 `YorozuyaCore` |
| **macOS 自动更新** | Sparkle 2（`SPUStandardUpdaterController`）+ EdDSA 签名 + GitHub Releases `appcast.xml` + CI 打 DMG/ZIP |
| **Web 端技术栈** | 独立 `apps/web`（Vite + React 19 + TanStack Router / Query + Tailwind v4 + Dexie + PWA），纯前端 SPA，不混入前端服务端逻辑 |
| **各端视觉调性** | 共享品牌双主题色彩基因，按平台差异化设计（Apple 走原生 HIG，Web 走现代桌面工作台） |
| **敏感数据同步** | Ask 问答、Records、地址夹、Vault 证件与重要文件全部纳入 E2EE 端到端加密同步 |
| **首版完成度** | 首版即做到扎实完善的日常主力水准，三阶段依次推进并通过各端门禁测试 |

---

## 3. E2EE 端到端加密同步协议

### 3.1 密钥体系与日常无感操作
- **主密钥**：首次开启同步时在客户端生成随机 256-bit `Sync Master Key (SMK)`，编码为 24 位人类可读 `Recovery Key`（`YORO-XXXX-XXXX-XXXX-XXXX-XXXX`）供用户备份；SMK 立即存入本机安全存储（Android Keystore / Apple Keychain / 浏览器 WebCrypto `non-extractable CryptoKey`）。
- **子密钥派生**：`HKDF-SHA256(ikm = SMK, salt = "yorozuya-e2ee-v1", info = "record" | "vault" | "pocket" | "blob")` 派生各集合独立 256-bit AES-GCM 密钥。
- **单条加密**：每条记录生成随机 96-bit IV，使用 `AES-256-GCM` 加密，AAD 绑定 `${userId}:${entityType}:${id}:${keyVersion}`，输出 `ciphertext || tag`（标准 16-byte GCM tag 尾拼）。
- **新设备无痛配对**：新设备登录 Portal 后生成临时 ECDH P-256 密钥对并展示配对二维码/6 位码；主设备扫码后用共享密钥加密 SMK 上传至 `/api/v1/sync/key-handoff`（TTL 120s，读后即焚），新设备拉取解密落盘。Apple 端同 Apple ID 可选通过 iCloud Keychain（`kSecAttrSynchronizable = true`）自动共享 SMK。
- **高敏访问保护**：打开 Vault 证件夹时，iOS/macOS 走 Face ID / Touch ID，Web 支持防窥遮罩与离开标签页自动锁定。

### 3.2 Portal 后端新增接口（`apps/portal`）
- `GET /api/v1/sync/pull?cursor=<bigint>&limit=200`：按单调递增 `server_seq` 游标增量拉取密文信封（避免四端时钟漂移漏数据）。
- `POST /api/v1/sync/push`：幂等批量提交密文信封，返回新 `serverCursor` 与冲突 ID 列表。
- `POST /api/v1/sync/blobs/presign-upload` & `GET /api/v1/sync/blobs/:blobId/download`：复用现有 S3/R2 与用户配额表存取客户端已加密的不可变密文附件。
- `POST /api/v1/sync/key-handoff` & `GET /api/v1/sync/key-handoff/:code`：一次性设备配对密钥中转（TTL 120s，读后即焚）。
- `POST /api/v1/ai/proxy`：登录用户托管 Profile 服务端流式代理（Key 不下发浏览器）及可选无状态转发，解决 Web 端 CORS 问题。
- `/api/v1/*` 增加受控 CORS 白名单（环境变量 `CORS_ALLOWED_ORIGINS`）。

---

## 4. 各端架构与首版范围

### 4.1 `packages/core`（TS 共享层）
- 消费 `packages/spec/` Schema 类型与 `presets/prompts.json`。
- 提供 Gemini Native + OpenAI Compatible 双协议流式 SSE Client（带日志脱敏）。
- 提供 `E2EECrypto`（WebCrypto）、`SyncClient`、以及完整 Pocket 计算引擎（汇率/含税免税、和历、五十音、坪畳与尺码换算）。

### 4.2 `apps/web`（纯前端 SPA/PWA）
- **技术栈**：Vite 6 + React 19 + TypeScript 5.9 + TanStack Router + TanStack Query + Tailwind CSS v4 + Dexie（IndexedDB）+ `vite-plugin-pwa`。
- **首版模块**：Vision 多图/粘贴板截图双栏解读与多轮追问、Ask 万事问、Records/Omnibook 统一时间线与搜索导出、Vault 证件夹与片假名地址夹、Pocket 全套离线小工具、Audio 导入解读与分片回放、设置中心（BYOK + Portal 6 位配对 + E2EE 同步与扫码配对）。

### 4.3 `apps/apple`（SwiftUI 原生：iOS 18+ & macOS 15+）
- **工程管理**：Tuist（`Project.swift` + `Package.swift` + `.tuist-version`），开启 `SWIFT_STRICT_CONCURRENCY = complete`，构建前脚本同步 `packages/spec/presets/prompts.json`。
- **共享核心 `YorozuyaCore`**：Spec 模型与预设加载、Gemini/OpenAI SSE 客户端、SwiftData 持久化、Keychain、CryptoKit E2EE（与 TS/Kotlin 互验）、Apple `Vision.framework` OCR、Pocket 计算引擎、Sync Client。
- **iOS（`YorozuyaIOS` + `ShareExtension` + `WidgetExtension`）**：原生 HIG 底部 Tab + iPad `NavigationSplitView`、Vision 相机/相册/系统分享解读、Shortcuts 截屏识图（App Intents）、Ask、F2F 面对面翻译、Pocket + 亮屏小组件、Face ID Vault 证件夹与地址夹、Records 时间线、Audio 后台分片稳录 + Live Activity。
- **macOS（`YorozuyaMac`）**：三栏 `NavigationSplitView` 工作台、`MenuBarExtra` 速查面板、`KeyboardShortcuts` 全局快捷键区域截屏 + Vision OCR 悬浮译卡、拖拽多图/音频解读、Touch ID Vault、**Sparkle 2 自动更新** + GitHub Actions CI 自动测试/签名/打包 DMG & ZIP/生成 `appcast.xml`。

---

## 5. 质量门禁与分阶段验收标准

1. **三端 E2EE 互验**：`packages/spec/fixtures/e2ee-test-vectors.json` 在 TypeScript（Vitest）、Kotlin（JUnit）、Swift（Swift Testing）三端全部通过。
2. **仓库守卫**：`python3 scripts/check_repo_guardrails.py` 扩展覆盖 `apps/web` 与 `apps/apple`，全部通过（零 SSOT 违规、零密钥泄漏）。
3. **Portal 门禁**：`cd apps/portal && pnpm typecheck && pnpm test && pnpm build` 通过。
4. **Core & Web 门禁**：`packages/core` 与 `apps/web` 的 `typecheck`、`vitest`、`vite build`（含 PWA manifest）全部通过。
5. **Android 门禁**：`cd apps/android && ./gradlew :app:verifyRoborazziDebug :app:lintDebug` 通过。
6. **Apple 门禁**：`cd apps/apple && tuist generate` 与 `xcodebuild test`（macOS & iOS Simulator）通过，且配置完整 GitHub Actions CI/Release 流水线。
