#!/usr/bin/env bash
set -euo pipefail

# Yorozuya Android 一键规范发版脚本（强制执行：红线检查 → 单测 & Lint → 正式签名打包 → 自动生成校验 .ydp → 发布 Release）
# 用法：
#   ./scripts/release_android.sh --title "v0.1.59 标题" --notes-file release_notes.md
#   ./scripts/release_android.sh --dry-run --title "v0.1.59 预演" --notes "测试说明"
#   ./scripts/release_android.sh --delta-history 5 --title "v0.1.66 标题" --notes "..."

REPO_ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ANDROID_DIR="$REPO_ROOT/apps/android"
GRADLE_FILE="$ANDROID_DIR/app/build.gradle.kts"

DRY_RUN=false
ALLOW_DIRTY=false
SKIP_DELTA=false
PREV_VERSION=""
DELTA_HISTORY=5
RELEASE_TITLE=""
RELEASE_NOTES=""
NOTES_FILE=""

while [[ $# -gt 0 ]]; do
  case "$1" in
    --dry-run) DRY_RUN=true; shift ;;
    --allow-dirty) ALLOW_DIRTY=true; shift ;;
    --skip-delta) SKIP_DELTA=true; shift ;;
    --from-version) PREV_VERSION="$2"; shift 2 ;;
    --delta-history) DELTA_HISTORY="$2"; shift 2 ;;
    --title) RELEASE_TITLE="$2"; shift 2 ;;
    --notes) RELEASE_NOTES="$2"; shift 2 ;;
    --notes-file) NOTES_FILE="$2"; shift 2 ;;
    -h|--help)
      sed -n '4,11p' "$0"
      exit 0
      ;;
    *) echo "❌ 未知参数: $1" >&2; exit 1 ;;
  esac
done

if ! [[ "$DELTA_HISTORY" =~ ^[0-9]+$ ]]; then
  echo "❌ --delta-history 必须为非负整数（当前: $DELTA_HISTORY）" >&2
  exit 1
fi

# 1. 自动补齐 Java 17 环境（macOS Homebrew）
if [[ -z "${JAVA_HOME:-}" && -d "/opt/homebrew/Cellar/openjdk@17" ]]; then
  LATEST_JDK17="$(ls -d /opt/homebrew/Cellar/openjdk@17/*/libexec/openjdk.jdk/Contents/Home 2>/dev/null | tail -n 1 || true)"
  if [[ -n "$LATEST_JDK17" ]]; then
    export JAVA_HOME="$LATEST_JDK17"
    export PATH="$JAVA_HOME/bin:$PATH"
  fi
fi

# 2. 检查分支与工作区
CURRENT_BRANCH="$(git -C "$REPO_ROOT" branch --show-current)"
if [[ "$CURRENT_BRANCH" != "main" && "$DRY_RUN" != "true" ]]; then
  echo "❌ 正式发版必须在 main 分支执行（当前分支: $CURRENT_BRANCH）" >&2
  exit 1
fi
if [[ "$ALLOW_DIRTY" != "true" && -n "$(git -C "$REPO_ROOT" status --porcelain --untracked-files=no)" ]]; then
  echo "❌ 工作区存在未提交改动，请先提交后再发版（预演可加 --allow-dirty --dry-run）" >&2
  exit 1
fi

# 3. 解析版本号与校验正式签名配置
VERSION_NAME="$(sed -nE 's/.*versionName *= *"([0-9]+\.[0-9]+\.[0-9]+)".*/\1/p' "$GRADLE_FILE" | head -n 1)"
VERSION_CODE="$(sed -nE 's/.*versionCode *= *([0-9]+).*/\1/p' "$GRADLE_FILE" | head -n 1)"
if [[ -z "$VERSION_NAME" || -z "$VERSION_CODE" ]]; then
  echo "❌ 无法从 $GRADLE_FILE 解析 versionName / versionCode" >&2
  exit 1
fi
TAG="v${VERSION_NAME}"
if git -C "$REPO_ROOT" rev-parse "$TAG" >/dev/null 2>&1; then
  if [[ "$DRY_RUN" != "true" ]]; then
    echo "❌ Tag $TAG 已存在，请先递增 apps/android/app/build.gradle.kts 中的 versionCode 与 versionName" >&2
    exit 1
  fi
fi

if [[ ! -f "$ANDROID_DIR/keystore.properties" && -z "${YOROZUYA_KEYSTORE_PATH:-}" ]]; then
  echo "❌ 缺少正式 Release 签名配置（apps/android/keystore.properties 或 YOROZUYA_KEYSTORE_PATH），拒绝发版！" >&2
  exit 1
fi

echo "🚀 准备发布 $TAG (versionCode=$VERSION_CODE, dryRun=$DRY_RUN)"

# 4. 强制执行红线检查、单测、UI 截图回归与 Android/Compose Lint
python3 "$REPO_ROOT/scripts/check_repo_guardrails.py"
(cd "$ANDROID_DIR" && ./gradlew :app:verifyRoborazziDebug :app:lintDebug :app:assembleRelease)

# 5. 准备发布产物目录并重命名 APK
STAGE_DIR="$(mktemp -d)"
trap 'rm -rf "$STAGE_DIR"' EXIT

RELEASE_APK_DIR="$ANDROID_DIR/app/build/outputs/apk/release"
for abi in arm64-v8a x86_64; do
  SRC_APK="$RELEASE_APK_DIR/app-${abi}-release.apk"
  if [[ ! -f "$SRC_APK" ]]; then
    echo "❌ 缺少构建产物: $SRC_APK" >&2
    exit 1
  fi
  cp "$SRC_APK" "$STAGE_DIR/yorozuya-${TAG}-${abi}-release.apk"
done

# 6. 自动基于最近正式版批量生成并校验 .ydp 增量补丁（默认覆盖最近 5 个正式版）
if [[ "$SKIP_DELTA" != "true" ]]; then
  BASE_VERSIONS=()
  if [[ -n "$PREV_VERSION" ]]; then
    if [[ "$PREV_VERSION" != "$TAG" ]]; then
      BASE_VERSIONS=("$PREV_VERSION")
    fi
  elif [[ "$DELTA_HISTORY" -gt 0 ]]; then
    while IFS= read -r ver; do
      [[ -n "$ver" ]] && BASE_VERSIONS+=("$ver")
    done < <(gh release list --limit 30 --json tagName,isDraft,isPrerelease -q "[.[] | select(.isDraft==false and .isPrerelease==false and .tagName != \"$TAG\") | .tagName][:${DELTA_HISTORY}] | .[]")
  fi

  if [[ ${#BASE_VERSIONS[@]} -gt 0 ]]; then
    echo "📦 正在拉取最近 ${#BASE_VERSIONS[@]} 个正式版 (${BASE_VERSIONS[*]}) 的 APK 以生成直达 $TAG 的增量补丁..."
    for base_ver in "${BASE_VERSIONS[@]}"; do
      BASE_DIR="$STAGE_DIR/prev/$base_ver"
      mkdir -p "$BASE_DIR"
      if ! gh release download "$base_ver" --dir "$BASE_DIR" -p "*.apk"; then
        echo "⚠️ 拉取历史版本 $base_ver 的 APK 失败，跳过该版本增量补丁" >&2
        continue
      fi
      for abi in arm64-v8a x86_64; do
        PREV_APK="$BASE_DIR/yorozuya-${base_ver}-${abi}-release.apk"
        NEW_APK="$STAGE_DIR/yorozuya-${TAG}-${abi}-release.apk"
        if [[ -f "$PREV_APK" ]]; then
          python3 "$REPO_ROOT/scripts/generate_apk_delta.py" \
            "$PREV_APK" "$NEW_APK" \
            --from-version "$base_ver" --to-version "$TAG" --abi "$abi" --verify
        else
          echo "⚠️ 历史版本 $base_ver 缺少 $PREV_APK，跳过 $abi 增量补丁" >&2
        fi
      done
    done
  else
    echo "⚠️ 未找到可用的历史正式版，跳过增量补丁生成" >&2
  fi
fi

echo "📋 待上传产物列表："
ls -lh "$STAGE_DIR"/yorozuya-"${TAG}"-*.apk "$STAGE_DIR"/yorozuya-"${TAG}"-*.ydp 2>/dev/null || true

if [[ "$DRY_RUN" == "true" ]]; then
  echo "✅ --dry-run 预演完成，未打 tag 与上传 Release。"
  exit 0
fi

# 7. 打 tag、推送并发布 GitHub Release
TITLE_ARG="${RELEASE_TITLE:-$TAG}"
git -C "$REPO_ROOT" tag -a "$TAG" -m "$TITLE_ARG"
git -C "$REPO_ROOT" push origin main "$TAG"

UPLOAD_FILES=("$STAGE_DIR"/yorozuya-"${TAG}"-*.apk)
shopt -s nullglob
DELTA_FILES=("$STAGE_DIR"/yorozuya-"${TAG}"-*.ydp)
shopt -u nullglob
if [[ ${#DELTA_FILES[@]} -gt 0 ]]; then
  UPLOAD_FILES+=("${DELTA_FILES[@]}")
fi

if [[ -n "$NOTES_FILE" ]]; then
  gh release create "$TAG" "${UPLOAD_FILES[@]}" --title "$TITLE_ARG" --notes-file "$NOTES_FILE"
elif [[ -n "$RELEASE_NOTES" ]]; then
  gh release create "$TAG" "${UPLOAD_FILES[@]}" --title "$TITLE_ARG" --notes "$RELEASE_NOTES"
else
  gh release create "$TAG" "${UPLOAD_FILES[@]}" --title "$TITLE_ARG" --generate-notes
fi

echo "✅ $TAG 发布完成！"
