"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { Moon, Sun } from "lucide-react";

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
        backgroundColor: "color-mix(in srgb, var(--bg) 85%, transparent)",
      }}
    >
      <div className="mx-auto flex h-full max-w-[1160px] items-center justify-between px-4 sm:px-10">
        <Link href="/" className="inline-flex items-center gap-2.5">
          <img
            src="/brand/app-icon.png"
            alt="万事屋"
            className="h-7 w-7 rounded-[7.5px] object-cover"
            style={{ outline: "1px solid var(--img-outline)", outlineOffset: "-1px" }}
          />
          <span className="text-[15px] font-semibold tracking-tight" style={{ color: "var(--ink)" }}>
            万事屋
          </span>
          <span className="hidden font-mono text-[11px] sm:inline" style={{ color: "var(--ink-3)" }}>
            Yorozuya
          </span>
        </Link>

        <nav className="hidden items-center gap-6 text-[13.5px] md:flex">
          <Link
            href="/#tryout"
            className="transition-colors hover:opacity-100"
            style={{ color: active === "home" ? "var(--ink-2)" : "var(--ink-2)" }}
          >
            贴边划译
          </Link>
          <Link href="/#pocket" className="transition-colors" style={{ color: "var(--ink-2)" }}>
            出示卡与小工具
          </Link>
          <Link href="/#ai" className="transition-colors" style={{ color: "var(--ink-2)" }}>
            AI 自定义
          </Link>
          <Link
            href="/changelog"
            className="transition-colors"
            style={{
              color: active === "changelog" ? "var(--ink)" : "var(--ink-2)",
              fontWeight: active === "changelog" ? 600 : 400,
            }}
          >
            更新日志
          </Link>
          <Link
            href="/faq"
            className="transition-colors"
            style={{
              color: active === "faq" ? "var(--ink)" : "var(--ink-2)",
              fontWeight: active === "faq" ? 600 : 400,
            }}
          >
            FAQ
          </Link>
        </nav>

        <div className="flex items-center gap-2 sm:gap-2.5">
          <Link
            href="/changelog"
            className="px-1 text-xs md:hidden"
            style={{ color: active === "changelog" ? "var(--ink)" : "var(--ink-2)" }}
          >
            更新日志
          </Link>

          <button
            type="button"
            onClick={toggleTheme}
            aria-label={theme === "dark" ? "切换为和纸浅色主题" : "切换为夜喫茶深色主题"}
            title={theme === "dark" ? "切换为浅色" : "切换为深色"}
            className="inline-flex h-8 w-8 items-center justify-center rounded-full border transition-transform active:scale-[0.96]"
            style={{ borderColor: "var(--line)", color: "var(--ink-2)" }}
          >
            {theme === "dark" ? <Sun className="h-3.5 w-3.5" /> : <Moon className="h-3.5 w-3.5" />}
          </button>

          <Link
            href="/admin"
            className="hidden px-1.5 text-[13px] transition-colors sm:inline-block"
            style={{ color: "var(--ink-3)" }}
          >
            控制台
          </Link>

          {downloadHref ? (
            <a
              href={downloadHref}
              className="inline-flex h-8 items-center rounded-full px-3.5 text-xs font-semibold transition-transform active:scale-[0.96] sm:h-[34px] sm:px-4 sm:text-[13px]"
              style={{ backgroundColor: "var(--cta-bg)", color: "var(--cta-ink)" }}
            >
              {latestVersion ? `下载 v${latestVersion}` : "下载 Android"}
            </a>
          ) : (
            <Link
              href="/changelog"
              className="inline-flex h-8 items-center rounded-full px-3.5 text-xs font-semibold transition-transform active:scale-[0.96] sm:h-[34px] sm:px-4 sm:text-[13px]"
              style={{ backgroundColor: "var(--cta-bg)", color: "var(--cta-ink)" }}
            >
              查看版本
            </Link>
          )}
        </div>
      </div>
    </header>
  );
}
