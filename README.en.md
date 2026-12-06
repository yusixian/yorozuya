# Yorozuya (万事屋)

<p align="center">
  <img src="docs/brand/yorozuya-promo.png" alt="Yorozuya Showcase" width="100%" />
</p>

<p align="center">
  <a href="README.md">简体中文</a>
  &nbsp;·&nbsp;
  <strong>English</strong>
  &nbsp;|&nbsp;
  <a href="https://github.com/yusixian/yorozuya">GitHub</a>
  &nbsp;·&nbsp;
  <a href="https://github.com/yusixian/yorozuya/releases">Releases</a>
  &nbsp;·&nbsp;
  <a href="https://github.com/yusixian/yorozuya/issues">Issues</a>
  &nbsp;·&nbsp;
  <a href="LICENSE">AGPL-3.0 License</a>
</p>

> A multimodal AI utility toolkit built for everyday life in Japan — **BYOK (Bring Your Own Key) · Local-First · Foldable-Native**
>
> Website: [https://yorozuya.cosine.ren/](https://yorozuya.cosine.ren/)

**Yorozuya** tackles the recurring pain points of living in Japan — immersive on-screen Japanese translation, decoding ward office notices and utility bills, reviewing medical prescriptions and rental contracts, long-form audio recording with on-device transcription & bilingual subtitles, plus offline pocket utilities for daily errands. The app runs **100% locally by default** with no mandatory account sign-up, encrypting your API keys in hardware-backed **Android Keystore (AES-GCM)**. An optional self-hostable portal (`apps/portal`) is also included for personal or friends-and-family APK distribution and sync.

> **About this project**: This is a **personal-use-driven** open-source project. Features and UX prioritize the author's real daily workflows and iterate organically with no commercial SLA. Development and testing focus primarily on wide-aspect foldable devices (`1:√2`), so standard candybar phone layouts are less thoroughly verified. Because iOS lacks cross-app accessibility text reading and system-level floating overlays, there is no iOS plan. Feel free to use it as-is or fork and tailor it to your needs.

---

## Core Features

### Android Client (`apps/android`)

- **Immersive Screen Translation · Screen Lens (`tools/lens`)**
  - **Accessibility-first precision reading**: Reads native screen text nodes directly and magnetically snaps to paragraph bounds as you drag the floating handle — near-zero latency with no constant screenshot OCR jitter.
  - **Dual-channel OCR fallback**: Seamlessly falls back to silent screenshot + on-device OCR for images, manga, games, and non-copyable UIs. Defaults to an on-demand **PP-OCRv5 ONNX** engine (strong recall on crisp UI text, small fonts, dark backgrounds, and mixed JP/ZH/EN), automatically falling back to bundled **ML Kit** until downloaded, with clear source badges (Exact / OCR / Visual).
  - **Effortless bilingual reading**: Instant offline draft translation followed by streaming AI refinement; long-press to peek at the underlying screen, freely resize or pin floating cards without blocking underlying apps, slow Japanese TTS playback, and zero-permission `ACTION_PROCESS_TEXT` selection translation.
- **Resilient Long-Form Recording & On-Device Live Subtitles (`tools/audio`)**
  - Foreground-service recording with a floating pill capsule, automatic 3–5 minute chunking to disk (AAC with WAV fallback) and SHA-256 verification.
  - One-tap **Mark** highlights during recording that align directly in AI summaries; seamless multi-chunk variable-speed playback via Media3 ExoPlayer and automatic offline retry via WorkManager.
  - Powered by `sherpa-onnx` for offline Japanese/multilingual ASR (SenseVoice / Moonshine / Zipformer + Silero VAD) and real-time bilingual subtitles.
- **Multi-Image Visual Analysis (`tools/vision`)**
  - Burst camera capture, multi-photo gallery pick, and Android Share Intent handoff with automatic EXIF orientation fixing and tiered compression.
  - Built-in Japan-life presets (ward office mail, prescriptions, rental leases, restaurant menus, freeform Q&A) with streaming output that surfaces key takeaways and action items first, plus multi-turn follow-ups and one-tap model re-runs.
- **Offline Pocket Utilities (`tools/pocket`)**
  - High-contrast full-screen communication cards (dietary restrictions, convenience store, daily phrases), personal katakana address card, multi-year JPY/CNY/USD FX & tax-free calculator, Japanese era (Wareki) converter, Kana reference, Tsubo/Tatami & clothing/shoe size converters, emergency contacts, inline AI form fill/audit, and AI-generated custom mini-tools.
- **Multi-Protocol BYOK & Foldable-Native Design**
  - Supports both **Gemini Native** and **OpenAI-Compatible** endpoints (SSE streaming, model discovery, redacted request logs), plus dedicated on-device/LAN model configuration.
  - Built for unfolded dual-pane layouts, Tabletop half-folded posture, and resizable split panes with two crafted themes: **Yoru-Kissa** (dark) and **Kinari-Washi** (light).

### Self-Hosted Portal & Sync Backend (`apps/portal`, Optional)

- Built with **Next.js 15 + React 19 + PostgreSQL + Drizzle ORM + Better Auth**, ready for one-command Docker Compose deployment.
- Includes landing page, changelog, FAQ, rolling APK distribution with GitHub Releases sync, S3 / Cloudflare R2 (or local volume) storage, passwordless 6-digit pairing login, encrypted server-managed AI config delivery, cloud backup, and bug report admin console.

---

## Repository Structure

```text
yorozuya/
├── packages/
│   └── spec/                   # Cross-platform Single Source of Truth (SSOT)
│       ├── schemas/            # JSON Schema (draft 2020-12): provider / prompt / record / screen-lens / pocket-tool
│       ├── presets/            # prompts.json (synced into Android build assets automatically — never copy manually)
│       └── fixtures/           # Fictional, anonymized Japan-life sample fixtures
├── apps/
│   ├── android/                # Native Android client (Kotlin + Jetpack Compose)
│   │   └── app/src/main/java/dev/yorozuya/app/
│   │       ├── core/           # ai / cloud / data / di / model / security / spec / speech / theme / translate / update / work
│   │       ├── tools/          # audio / lens / pocket / vision
│   │       └── ui/             # adaptive / components / detail / settings
│   └── portal/                 # Optional self-hosted web portal & API (Next.js 15 + PostgreSQL)
├── scripts/                    # Repo guardrails, YDP1 APK delta generator, git hooks setup & release script
├── docs/                       # Brand assets & design notes
├── CONTRIBUTING.md             # Contributor guide
└── AGENTS.md                   # Engineering conventions & guardrails
```

---

## Tech Stack

| Module | Technologies |
| --- | --- |
| **Android** | Kotlin 2.1, Jetpack Compose (BOM 2025.04), Room, DataStore, WorkManager, OkHttp + SSE, Media3 ExoPlayer, ONNX Runtime (PP-OCRv5), ML Kit (OCR & Translate), `sherpa-onnx`, `androidx.window` |
| **Portal** | Next.js 15, React 19, TypeScript 5, Tailwind CSS v4, Drizzle ORM, PostgreSQL, Better Auth, AWS S3 SDK (Cloudflare R2 compatible) |
| **Spec** | JSON Schema (draft 2020-12) |

---

## Quick Start

### 1. Build & Run the Android App

**Requirements**: JDK 17+, Android SDK (`compileSdk = 35`, `minSdk = 26`), Android Studio or Gradle CLI.

```bash
# Optional: enable local pre-commit / pre-push guardrails
bash scripts/setup_hooks.sh

cd apps/android

# Run unit tests & Android/Compose Lint
./gradlew :app:testDebugUnitTest :app:lintDebug

# Build Debug APK (first build auto-downloads sherpa-onnx AAR into app/libs/)
./gradlew :app:assembleDebug
```

Generated APKs are placed under `apps/android/app/build/outputs/apk/debug/`.

#### Optional Local Configuration (Not Committed)

- **Default Portal URL**: Add `yorozuya.cloudBaseUrl=https://your-portal.example.com` in `apps/android/local.properties`, or set `YOROZUYA_CLOUD_BASE_URL`.
- **Release Signing**: Configure `apps/android/keystore.properties` (`storeFile` / `storePassword` / `keyAlias` / `keyPassword`) or environment variables `YOROZUYA_KEYSTORE_PATH`, `YOROZUYA_KEYSTORE_PASSWORD`, `YOROZUYA_KEY_ALIAS`, `YOROZUYA_KEY_PASSWORD`.

### 2. Run the Self-Hosted Portal Locally (Optional)

**Requirements**: Node.js 20+, `pnpm`, PostgreSQL 16+ (or Docker).

```bash
cd apps/portal
cp .env.example .env
# Fill in DATABASE_URL, BETTER_AUTH_SECRET, CONFIG_ENCRYPTION_KEY, etc.

pnpm install
pnpm dev
```

You can also spin up PostgreSQL + Portal together via [apps/portal/compose.yaml](apps/portal/compose.yaml).

```bash
# Typecheck & unit tests
pnpm typecheck
pnpm test
```

---

## Privacy, Security & Disclaimer

- **Local-First**: Works completely standalone with no backend required. API keys are stored exclusively in Android Keystore (AES-GCM), and request logs / diagnostics are redacted before display or export.
- **Public Third-Party Endpoints**: Fallback Japanese TTS (`JapaneseTtsPlayer.kt`) and FX rate lookups (`FxRateRepository.kt`) call public third-party endpoints. This project is intended for personal learning and everyday use with no uptime guarantee for external services — please respect their terms of service.
- **Anonymized Data**: All sample texts, address cards, showcase assets, and test fixtures in this repository are fictional.

---

## Acknowledgements

- [ArtiDeck](https://artideck.dev/) — Interactive prototyping and visual design review workflow.
- [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) — On-device offline speech recognition and VAD.
- [RapidOCR](https://github.com/RapidAI/RapidOCR) / PaddleOCR — On-device PP-OCRv5 ONNX models.

## Contributing

Bug reports, new Japan-life scenario ideas, and pull requests are welcome via [GitHub Issues](https://github.com/yusixian/yorozuya/issues) and [yusixian/yorozuya](https://github.com/yusixian/yorozuya)! Please read [CONTRIBUTING.md](CONTRIBUTING.md) first for architecture boundaries, SSOT conventions, and commit guidelines.

## Support

If **Yorozuya** makes your life in Japan or your own development a little easier, consider giving the [GitHub repo](https://github.com/yusixian/yorozuya) a ⭐ Star, or buying the author a coffee on [Afdian](https://afdian.com/a/cosyu) — every bit of encouragement is appreciated!

## License

Licensed under the **GNU Affero General Public License v3.0 ([AGPL-3.0](LICENSE))**:

- You are free to use, study, modify, and redistribute this software.
- If you distribute modified versions or run a modified server (such as `apps/portal`) over a network, you must make the complete modified source code available under the same AGPL-3.0 license and preserve original copyright notices.
