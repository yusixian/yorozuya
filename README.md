# Yorozuya（万事屋）

> 面向在日生活场景的个人多模态 AI 工具箱（海獭吉祥物主题 · BYOK · Local-First）

## 项目定位

**Yorozuya** 是一个个人自用优先、数据本地存储、自带 API Key（BYOK）的日本生活多模态辅助工具箱。聚焦在日高频痛点场景——役所公文与账单解读、医院医嘱与处方药说明、租房合同避坑、餐厅菜单点菜、长对话录音整理等——帮助快速提取核心结论与可执行行动项。

- **Phase 1（当前阶段）**：Android 原生 MVP（Kotlin + Jetpack Compose + Material 3）
- **架构原则**：`Core + Tools` 模块化分层 + `packages/spec` 作为跨端唯一事实源（SSOT）
- **视觉主题**：双主题设计——默认暗色 **Yoru-Kissa（夜喫茶）** 与亮色 **Kinari-Washi（生成和纸）**
- **隐私与安全**：无强制云端账号，API Key 通过系统硬件级密钥库（Android Keystore AES-GCM）加密存储，记录默认仅保留在本地设备

## 仓库结构

```text
yorozuya/
├── packages/
│   └── spec/                   # 跨端唯一事实源（SSOT）
│       ├── schemas/            # JSON Schema (draft 2020-12)
│       │   ├── provider.schema.json
│       │   ├── prompt.schema.json
│       │   └── record.schema.json
│       ├── presets/
│       │   └── prompts.json    # 内置日本生活 Prompt 预设
│       └── fixtures/
│           └── sample-records.json
└── apps/
    └── android/                # Phase 1 Android MVP (Kotlin + Compose)
        ├── app/src/main/java/dev/yorozuya/app/
        │   ├── core/           # theme / model / security / ai
        │   └── tools/          # audio / vision 工具模块
        └── gradle/
```

## 核心设计要点

1. **SSOT 同步机制**：`apps/android/app/build.gradle.kts` 在构建时通过 Gradle Copy 任务将 `packages/spec/presets/prompts.json` 自动同步到生成资产目录，避免多端手动复制漂移。
2. **多协议 BYOK 适配**：内置 `gemini_native` 与 `openai_compatible` 双协议客户端接口，支持 SSE 流式输出。
3. **可扩展工具箱**：音频长录音解读（`tools/audio`）与拍照/相册图文解读（`tools/vision`）共享统一记录模型与系统 Share Intent 入口。
