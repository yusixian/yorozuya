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

- **本地提交门禁**：首次克隆后运行 `bash scripts/setup_hooks.sh` 启用 `.githooks/`（提交前自动运行 `python3 scripts/check_repo_guardrails.py` 拦截 SSOT 违规、原生 M3 控件回流与密钥泄漏；推送前自动跑 Android 单测）。
- **静态检查**：提交前可运行 `cd apps/android && ./gradlew :app:testDebugUnitTest :app:lintDebug`（含 Android Lint 与 Compose Rules，`abortOnError = true`）。
- **正式发版**：统一使用一键脚本 `./scripts/release_android.sh --title "vX.Y.Z 标题" --notes "..."`，脚本会自动执行红线检查、单测、Lint、正式签名打包，并调用 `scripts/generate_apk_delta.py --verify` 基于上一正式版生成 `.ydp` 增量补丁一并上传至 GitHub Release；`.github/workflows/release-guard.yml` 会在发布后自动校验附件完整性。
