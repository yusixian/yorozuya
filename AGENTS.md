# AGENTS.md

本文件定义 `yorozuya` 仓库的协作与工程规范。

## 基本约定

- **交流语言**：始终使用中文进行沟通、文档编写与代码注释说明。
- **提交规范**：遵循 Angular Commit 规范（`feat` / `fix` / `docs` / `style` / `refactor` / `test` / `chore`），提交前核对暂存 diff。
- **严格脱敏与原创性**：
  - 严禁在代码、注释、文档、Schema、Fixture 或提交信息中出现任何真实 API Key、个人域名、隐私信息或外部参考仓库名称。
  - 所有示例数据必须为虚构且脱敏的日本生活模拟场景。
- **SSOT 原则**：
  - `packages/spec/` 是数据结构与内置 Prompt 预设的唯一事实源。
  - 修改模型或预设时，必须先更新 `packages/spec/`，再同步客户端反序列化模型与测试，禁止手工复制一份静态 `prompts.json` 到 `apps/android/app/src/main/assets/`。

## 架构边界

- `apps/android/` 采用 `core/`（主题、模型、安全存储、AI 客户端）+ `tools/`（`audio`、`vision` 等独立工具场景）分层。
- `ProviderProfile` 绝不持久化明文 API Key，仅保存 `secretRef` 引用，由 `KeystoreSecretStore` 管理密文。
- 所有业务记录主键采用 UUIDv7，媒体分片/图片携带 `sha256` 校验和，支持软删除（`deletedAt`）与更新时间（`updatedAt`）。

## Anjian 远程制品工作流

本仓库使用 Anjian 管理设计稿、评审报告等远程制品（`.anjian/` 目录由工作流自动维护，本地运行状态 `.anjian/.state/` 已加入 `.gitignore`）。

需要发布、同步或查看 Anjian 制品时，使用本地安装的 Anjian CLI 脚本（请通过环境变量或本地路径指定）：

```bash
node "${ANJIAN_CLI_PATH:-<path-to-anjian>/anjian.cjs}" --help
```

## Android 发版与工程门禁规范

- **本地提交门禁**：首次克隆后运行 `bash scripts/setup_hooks.sh` 启用 `.githooks/`（提交前自动运行 `python3 scripts/check_repo_guardrails.py` 拦截 SSOT 违规、原生 M3 控件回流与密钥泄漏；推送前自动跑 Android 单测）。**严禁使用 `--no-verify` 绕过门禁**。
- **静态检查与 UI 截图回归**：修改 Android 代码或 UI 后、提交前必须运行：
  ```bash
  cd apps/android && ./gradlew :app:verifyRoborazziDebug :app:lintDebug
  ```
  （涵盖全部 JVM 单元测试、Compose 多视口布局断言与像素级截图回归、Android Lint 与 Compose Rules，`abortOnError = true`）。
- **门禁失败自修复闭环（Agent 必须遵守）**：
  - `check_repo_guardrails.py` 报错：直接修复违规代码（如换用 `Yorozuya*` 原语、清理密钥或静态 `prompts.json`），不得擅自扩大白名单。
  - `lintDebug` 报错：优先修复真实缺陷（API 兼容、权限、`UnrememberedMutableState` 等），不得随意将规则降级。
  - `verifyRoborazziDebug` 报错：**必须先查看 `apps/android/app/build/outputs/roborazzi/*_compare.png` 差异对比图**；若是意外排版回归（如窄栏徽章竖排、矮屏弹窗裁切），直接修布局直到校验通过；仅在确认是有意 UI 改版且多视口视觉验收无误后，才执行 `./gradlew :app:recordRoborazziDebug` 更新 `apps/android/app/src/test/snapshots/images/` 基线并一并提交。
  - 新增或大改关键页面/弹窗时，需同步补充 `UiLayoutAndSnapshotTest.kt` 的多视口（直板机 / 折叠屏窄栏 / 横屏矮屏）断言与基线。
- **真机 / 模拟器 E2E 冒烟**：发版前或涉及启动/混淆/核心导航大改时，可连接真机或模拟器执行 `./scripts/run_e2e_maestro.sh`（剧本位于 `.maestro/`，验收截图输出至 `apps/android/build/maestro-screenshots/`）。
- **正式发版**：统一使用一键脚本 `./scripts/release_android.sh --title "vX.Y.Z 标题" --notes "..."`，脚本会自动执行红线检查、单测 + Roborazzi 截图校验、Lint、正式签名打包，并调用 `scripts/generate_apk_delta.py --verify` 基于上一正式版生成 `.ydp` 增量补丁一并上传至 GitHub Release；`.github/workflows/release-guard.yml` 会在发布后自动校验附件完整性。
