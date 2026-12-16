#!/usr/bin/env python3
"""
Yorozuya 仓库工程红线守门脚本（供 pre-commit / pre-push / GitHub Actions CI 强制拦截）。
检查项：
1. SSOT 原则：禁止在 apps/android/app/src/main/assets/ 手工复制 prompts.json。
2. 自研 UI 原语原则：禁止在业务代码中回流原生 M3 弹窗/按钮/开关/芯片/下拉菜单。
3. 密钥与私钥防泄漏：禁止提交真实 API Key、GitHub PAT、私钥文件或 keystore.properties。
4. 版本号规范：校验 build.gradle.kts 中 versionCode 与 versionName 格式。
"""

from __future__ import annotations

import pathlib
import re
import subprocess
import sys

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent

# 允许封装底层 M3 原语的白名单文件（含少量历史待迁移文件，禁止再新增）
M3_ALLOWLIST = {
    "apps/android/app/src/main/java/dev/yorozuya/app/ui/components/YorozuyaChrome.kt",
    # TODO: 存量文件，后续重构为 Yorozuya* 自研原语后移除
    "apps/android/app/src/main/java/dev/yorozuya/app/ui/settings/CloudAndFeedbackPanels.kt",
}

FORBIDDEN_M3_CALLS = [
    ("AlertDialog(", "请使用 YorozuyaDialog 替代原生 M3 AlertDialog"),
    ("OutlinedButton(", "请使用 YorozuyaGhostButton 替代原生 M3 OutlinedButton"),
    ("TextButton(", "请使用 YorozuyaGhostButton / yorozuyaClickable 替代原生 M3 TextButton"),
    ("FilterChip(", "请使用 YorozuyaChoiceChip 替代原生 M3 FilterChip"),
    ("AssistChip(", "请使用 YorozuyaChoiceChip 替代原生 M3 AssistChip"),
    ("DropdownMenu(", "请使用 YorozuyaDropdownMenu 替代原生 M3 DropdownMenu"),
    ("Switch(", "请使用 YorozuyaSwitch 替代原生 M3 Switch"),
    ("Checkbox(", "请使用 YorozuyaCheckbox 替代原生 M3 Checkbox"),
]

SECRET_PATTERNS = [
    ("OpenAI/DeepSeek API Key", re.compile(r"\bsk-(?:proj-)?[A-Za-z0-9_-]{24,}\b")),
    ("Google/Gemini API Key", re.compile(r"\bAIza[0-9A-Za-z_-]{35}\b")),
    ("GitHub Classic PAT", re.compile(r"\bghp_[A-Za-z0-9]{30,}\b")),
    ("GitHub Fine-Grained PAT", re.compile(r"\bgithub_pat_[A-Za-z0-9_]{30,}\b")),
    ("Private Key PEM", re.compile(r"-----BEGIN [A-Z ]*PRIVATE KEY-----")),
]

TEXT_EXTENSIONS = {
    ".kt", ".kts", ".java", ".swift", ".xml", ".json", ".ts", ".tsx", ".js", ".mjs", ".cjs",
    ".py", ".sh", ".yml", ".yaml", ".md", ".properties", ".pro", ".toml",
}

FORBIDDEN_TRACKED_PATTERNS = [
    re.compile(r"(^|/)keystore\.properties$"),
    re.compile(r"\.(jks|keystore|p12|pem)$", re.IGNORECASE),
    re.compile(r"(^|/)\.env(\.local|\.production)?$"),
]


def git_tracked_and_staged_files() -> list[str]:
    proc = subprocess.run(
        ["git", "ls-files"],
        cwd=REPO_ROOT,
        capture_output=True,
        text=True,
        check=True,
    )
    files = set(line.strip() for line in proc.stdout.splitlines() if line.strip())
    staged = subprocess.run(
        ["git", "diff", "--cached", "--name-only", "--diff-filter=ACMR"],
        cwd=REPO_ROOT,
        capture_output=True,
        text=True,
        check=True,
    )
    for line in staged.stdout.splitlines():
        if line.strip():
            files.add(line.strip())
    return sorted(files)


def check_ssot_prompts(files: list[str], errors: list[str]) -> None:
    forbidden_prompts = REPO_ROOT / "apps/android/app/src/main/assets/prompts.json"
    forbidden_spec_prompts = REPO_ROOT / "apps/android/app/src/main/assets/spec/prompts.json"
    for p in (forbidden_prompts, forbidden_spec_prompts):
        if p.exists():
            errors.append(
                f"[SSOT] 禁止在 {p.relative_to(REPO_ROOT)} 手工存放静态 prompts.json，必须由 packages/spec/presets/prompts.json 构建期同步。"
            )
    for rel in files:
        if rel.endswith("/prompts.json") and rel != "packages/spec/presets/prompts.json":
            errors.append(
                f"[SSOT] 禁止将静态 prompts.json 纳入 Git 追踪: {rel}（唯一事实源为 packages/spec/presets/prompts.json）。"
            )


def check_forbidden_tracked_files(files: list[str], errors: list[str]) -> None:
    for rel in files:
        for pat in FORBIDDEN_TRACKED_PATTERNS:
            if pat.search(rel):
                errors.append(f"[SECRET] 禁止将敏感凭证/签名文件纳入 Git 追踪: {rel}")


def check_m3_primitives(errors: list[str]) -> None:
    kt_root = REPO_ROOT / "apps/android/app/src/main/java"
    if not kt_root.exists():
        return
    call_regexes = [
        (token, re.compile(r"(?<![A-Za-z0-9_])" + re.escape(token)), hint)
        for token, hint in FORBIDDEN_M3_CALLS
    ]
    for path in sorted(kt_root.rglob("*.kt")):
        rel = path.relative_to(REPO_ROOT).as_posix()
        if rel in M3_ALLOWLIST:
            continue
        text = path.read_text(encoding="utf-8", errors="ignore")
        for lineno, line in enumerate(text.splitlines(), start=1):
            stripped = line.lstrip()
            if stripped.startswith("//") or stripped.startswith("*") or stripped.startswith("/*"):
                continue
            for token, regex, hint in call_regexes:
                if regex.search(line):
                    errors.append(f"[M3_BAN] {rel}:{lineno} 检测到 `{token}` — {hint}")


FAKE_TEST_KEY_HINT = re.compile(r"sk-(?:test|demo|fake|mock|example|super-secret)", re.IGNORECASE)


def check_secrets(files: list[str], errors: list[str]) -> None:
    for rel in files:
        p = REPO_ROOT / rel
        if not p.is_file() or p.suffix.lower() not in TEXT_EXTENSIONS:
            continue
        if rel.startswith(".anjian/"):
            continue
        is_test_file = "/test/" in rel or "/__tests__/" in rel or rel.endswith("Test.kt") or rel.endswith(".test.ts")
        text = p.read_text(encoding="utf-8", errors="ignore")
        for lineno, line in enumerate(text.splitlines(), start=1):
            for label, pat in SECRET_PATTERNS:
                m = pat.search(line)
                if m:
                    if is_test_file and FAKE_TEST_KEY_HINT.search(m.group(0)):
                        continue
                    errors.append(f"[SECRET] {rel}:{lineno} 疑似包含真实 {label}，请立即脱敏移除")


def check_android_version(errors: list[str]) -> None:
    gradle = REPO_ROOT / "apps/android/app/build.gradle.kts"
    if not gradle.is_file():
        return
    text = gradle.read_text(encoding="utf-8")
    vc = re.search(r"versionCode\s*=\s*(\d+)", text)
    vn = re.search(r'versionName\s*=\s*"(\d+\.\d+\.\d+)"', text)
    if not vc or int(vc.group(1)) <= 0:
        errors.append("[VERSION] apps/android/app/build.gradle.kts 缺少合法的正整数 versionCode")
    if not vn:
        errors.append('[VERSION] apps/android/app/build.gradle.kts 的 versionName 必须符合 "X.Y.Z" 语义化版本格式')


def main() -> int:
    errors: list[str] = []
    files = git_tracked_and_staged_files()

    check_ssot_prompts(files, errors)
    check_forbidden_tracked_files(files, errors)
    check_m3_primitives(errors)
    check_secrets(files, errors)
    check_android_version(errors)

    if errors:
        print("❌ Yorozuya 工程红线检查未通过：", file=sys.stderr)
        for err in errors:
            print(f"  - {err}", file=sys.stderr)
        return 1

    print("✅ Yorozuya 工程红线检查通过（SSOT / 自研原语 / 脱敏防泄漏 / 版本规范）。")
    return 0


if __name__ == "__main__":
    sys.exit(main())
