# 贡献指南（Contributing to Yorozuya）

感谢你对 **Yorozuya（万事屋）** 的兴趣！无论是修复 Bug、补充在日生活场景、改进折叠屏适配、完善自托管门户，还是优化文档与测试，都非常欢迎。

---

## 1. 架构与工程约定

开始修改代码前，请了解仓库的三条核心原则：

1. **SSOT（唯一事实源）原则**
   - `packages/spec/` 是跨端数据结构（JSON Schema）与内置 Prompt 预设（`presets/prompts.json`）的唯一事实源。
   - 修改模型或预设时，请先更新 `packages/spec/`，再同步客户端反序列化模型与测试；**切勿**手工复制 `prompts.json` 到 `apps/android/app/src/main/assets/`（构建时由 Gradle 任务 `syncSpecPrompts` 自动同步）。
2. **分层清晰**
   - `apps/android/` 按 `core/`（底层能力：AI 客户端、安全存储、数据库、语音/翻译引擎、主题）+ `tools/`（独立工具场景：`audio` / `lens` / `pocket` / `vision`）+ `ui/` 分层组织，避免工具模块间直接耦合。
   - `apps/portal/` 为完全可选的自托管服务端，Android 端核心功能必须保证在无后端、纯 BYOK 模式下独立可用。
3. **安全与脱敏红线**
   - 严禁在代码、注释、测试夹具、截图、文档或提交信息中包含任何真实 API Key、Token、密码、真实个人域名、本机绝对路径或隐私信息。
   - `ProviderProfile` 绝不持久化明文 API Key，只能保存 `secretRef` 引用并由 `KeystoreSecretStore` 管理密文。
   - 所有示例与测试数据请使用虚构的日本生活模拟场景（域名使用 `example.com` / `example.invalid`，号码使用 `080-0000-xxxx` 等占位号段）。

---

## 2. 本地开发与验证

### Android（`apps/android`）

```bash
cd apps/android

# 单元测试（每次提交前请确保全绿）
./gradlew testDebugUnitTest

# 编译 Debug APK
./gradlew assembleDebug
```

> 首次构建时，`ensureSherpaOnnxAar` 任务会自动下载 `sherpa-onnx` 预编译 AAR 至 `apps/android/app/libs/`（已加入 `.gitignore`）。

### 自托管门户（`apps/portal`）

```bash
cd apps/portal

pnpm install
pnpm typecheck
pnpm test
pnpm build
```

---

## 3. 提交规范与 PR 流程

1. **分支命名**：从最新 `main` 拉取语义化分支，例如 `feat/lens-ocr-cache`、`fix/audio-tail-trim`、`docs/readme-update`。
2. **Commit Message**：遵循 [Angular / Conventional Commits](https://www.conventionalcommits.org/) 规范：
   - 类型：`feat` / `fix` / `docs` / `style` / `refactor` / `perf` / `test` / `chore`
   - 示例：`feat(lens): add vertical Japanese text block snapping`
3. **Pull Request 清单**：
   - 变更聚焦单一主题，保持 Diff 清晰易读。
   - 附带变更说明与测试验证结果；涉及 UI/交互改动时，建议附带截图或短录屏（请先核对画面不含个人通知栏、真实账号或聊天隐私）。
   - 修改 `packages/spec/` 时，请同步补充或更新对应序列化与回归测试。
   - 暂存前请自查 `git diff --cached`，确认未误入 `.env`、`local.properties`、`keystore.properties` 等本地文件。

---

## 4. 反馈问题与提出建议

- **Bug 反馈**：请附带设备型号、Android 版本、应用版本号（可在应用内「设置 → 关于」查看）、复现步骤以及脱敏后的日志。
- **安全漏洞**：如果发现密钥存储、加密或服务端鉴权相关的安全问题，请勿直接公开在 Issue 中贴出利用细节，优先通过 GitHub Security Advisories 私密报告。
