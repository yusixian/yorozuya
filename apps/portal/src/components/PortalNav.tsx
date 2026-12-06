"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { Download, Moon, Sun } from "lucide-react";

interface PortalNavProps {
  active?: "home" | "changelog" | "faq";
  downloadHref?: string | null;
  latestVersion?: string | null;
}

export function PortalNav({ active = "home", downloadHref, latestVersion }: PortalNavProps) {
  const [theme, setTheme] = useState<"dark" | "light">("dark");

  useEffect(() => {
    const current = document.documentElement.getAttribute("data-theme");
    if (current === "light" || current === "dark") {
      setTheme(current);
    }
  }, []);

  const toggleTheme = () => {
    const next = theme === "dark" ? "light" : "dark";
    setTheme(next);
    document.documentElement.setAttribute("data-theme", next);
    try {
      localStorage.setItem("yorozuya-theme", next);
    } catch {
      // ignore storage errors in restricted WebViews
    }
  };

  return (
    <header
      className="sticky top-0 z-40 h-16 border-b backdrop-blur-md transition-colors"
      style={{
        borderColor: "var(--line)",
        backgroundColor: "color-mix(in srgb, var(--bg) 82%, transparent)",
      }}
    >
      <div className="mx-auto flex h-full max-w-[1220px] items-center justify-between px-4 sm:px-8 xl:pl-16">
        <div className="flex items-center gap-4 sm:gap-5">
          <Link href="/" className="inline-flex items-center gap-2.5 text-[15px] font-semibold tracking-tight">
            <span
              className="h-7 w-7 shrink-0 overflow-hidden rounded-full border"
              style={{ borderColor: "var(--accent-line)" }}
            >
              <img
                src="/brand/otter-icon-dark.jpg"
                alt="万事屋"
                className="h-full w-full object-cover"
              />
            </span>
            <span style={{ color: "var(--ink)" }}>万事屋</span>
          </Link>

          <span className="hidden text-sm font-light sm:inline" style={{ color: "var(--line-strong)" }}>
            /
          </span>

          <nav className="hidden items-center gap-5 text-[13.5px] sm:flex">
            <Link
              href="/#sandbox"
              className="transition-colors hover:opacity-100"
              style={{ color: active === "home" ? "var(--ink)" : "var(--ink-2)" }}
            >
              吸附翻译
            </Link>
            <Link
              href="/#privacy"
              className="transition-colors hover:opacity-100"
              style={{ color: "var(--ink-2)" }}
            >
              本机隐私
            </Link>
            <Link
              href="/changelog"
              className="transition-colors hover:opacity-100"
              style={{
                color: active === "changelog" ? "var(--ink)" : "var(--ink-2)",
                fontWeight: active === "changelog" ? 600 : 400,
              }}
            >
              更新日志
            </Link>
            <Link
              href="/faq"
              className="transition-colors hover:opacity-100"
              style={{
                color: active === "faq" ? "var(--ink)" : "var(--ink-2)",
                fontWeight: active === "faq" ? 600 : 400,
              }}
            >
              FAQ
            </Link>
          </nav>
        </div>

        <div className="flex items-center gap-2 sm:gap-3">
          <Link
            href="/changelog"
            className="text-xs sm:hidden"
            style={{ color: active === "changelog" ? "var(--ink)" : "var(--ink-2)" }}
          >
            更新日志
          </Link>
          <button
            type="button"
            onClick={toggleTheme}
            aria-label={theme === "dark" ? "切换为和纸浅色主题" : "切换为夜喫茶深色主题"}
            title={theme === "dark" ? "切换为生成和纸浅色" : "切换为夜喫茶深色"}
            className="inline-flex h-8 w-8 items-center justify-center rounded-full border transition-colors"
            style={{ borderColor: "var(--line)", color: "var(--ink-2)" }}
          >
            {theme === "dark" ? <Sun className="h-3.5 w-3.5" /> : <Moon className="h-3.5 w-3.5" />}
          </button>

          <Link
            href="/admin"
            className="hidden px-2 text-[13px] transition-colors sm:inline-block"
            style={{ color: "var(--ink-2)" }}
          >
            控制台
          </Link>

          {downloadHref ? (
            <a
              href={downloadHref}
              className="inline-flex items-center gap-1.5 rounded-full px-3.5 py-1.5 text-xs font-semibold transition-opacity hover:opacity-90 sm:px-4 sm:py-2 sm:text-[13px]"
              style={{ backgroundColor: "var(--cta-bg)", color: "var(--cta-ink)" }}
            >
              <Download className="h-3.5 w-3.5" />
              <span>{latestVersion ? `下载 v${latestVersion}` : "下载 Android"}</span>
            </a>
          ) : (
            <Link
              href="/changelog"
              className="inline-flex items-center gap-1.5 rounded-full px-3.5 py-1.5 text-xs font-semibold transition-opacity hover:opacity-90"
              style={{ backgroundColor: "var(--cta-bg)", color: "var(--cta-ink)" }}
            >
              <span>查看版本</span>
            </Link>
          )}
        </div>
      </div>
    </header>
  );
}
