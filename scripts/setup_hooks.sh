#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "$0")/.." && pwd)"
chmod +x "$REPO_ROOT/.githooks/pre-commit" "$REPO_ROOT/.githooks/pre-push" "$REPO_ROOT/scripts/check_repo_guardrails.py" "$REPO_ROOT/scripts/release_android.sh" 2>/dev/null || true
git -C "$REPO_ROOT" config core.hooksPath .githooks
echo "✅ 已启用仓库本地 Git Hooks（core.hooksPath = .githooks）"
