#!/usr/bin/env bash
set -euo pipefail

# 一键推送已签名 APK 到自托管万事屋 Portal
# 用法：
#   PORTAL_URL="https://yorozuya.example.com" \
#   RELEASE_UPLOAD_TOKEN="..." \
#   ./scripts/publish-apk.sh path/to/app-release.apk 0.1.30 31 "本次更新日志"

if [ "$#" -lt 3 ]; then
  echo "Usage: PORTAL_URL=... RELEASE_UPLOAD_TOKEN=... $0 <apk_path> <version_name> <version_code> [changelog]" >&2
  exit 1
fi

APK_PATH="$1"
VERSION_NAME="$2"
VERSION_CODE="$3"
CHANGELOG="${4:-}"
GIT_SHA="$(git rev-parse --short HEAD 2>/dev/null || echo '')"

if [ ! -f "$APK_PATH" ]; then
  echo "APK file not found: $APK_PATH" >&2
  exit 1
fi

: "${PORTAL_URL:?请设置 PORTAL_URL（例如 https://yorozuya.example.com）}"
: "${RELEASE_UPLOAD_TOKEN:?请设置 RELEASE_UPLOAD_TOKEN}"

curl -fsS -X POST "${PORTAL_URL%/}/api/v1/releases/upload" \
  -H "X-Release-Token: ${RELEASE_UPLOAD_TOKEN}" \
  -F "file=@${APK_PATH};type=application/vnd.android.package-archive" \
  -F "versionName=${VERSION_NAME}" \
  -F "versionCode=${VERSION_CODE}" \
  -F "gitSha=${GIT_SHA}" \
  -F "title=v${VERSION_NAME}" \
  -F "changelog=${CHANGELOG}" \
  -F "published=true"

echo ""
echo "发布完成：v${VERSION_NAME} (build ${VERSION_CODE})"
