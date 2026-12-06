#!/usr/bin/env bash
set -euo pipefail

# 在已连接的真机或 Android 模拟器上运行 Maestro E2E 冒烟剧本，并将验收截图输出到 build/maestro-screenshots/
REPO_ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT_DIR="$REPO_ROOT/apps/android/build/maestro-screenshots"
mkdir -p "$OUT_DIR"

if ! command -v maestro >/dev/null 2>&1; then
  echo "❌ 未检测到 maestro CLI，请先安装：curl -Ls \"https://get.maestro.mobile.dev\" | bash" >&2
  exit 1
fi

echo "🚀 开始运行 Maestro E2E 冒烟剧本，截图输出目录：$OUT_DIR"
(cd "$OUT_DIR" && maestro test "$REPO_ROOT/.maestro")
echo "✅ Maestro E2E 冒烟通过！验收截图位于：$OUT_DIR"
ls -lh "$OUT_DIR"/*.png 2>/dev/null || true
