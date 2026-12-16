"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { Moon, Sun } from "lucide-react";
import { GITHUB_REPO_URL } from "@/lib/links";
import { GithubMark } from "./GithubMark";

interface PortalNavProps {
  active?: "home" | "changelog" | "faq";
  downloadHref?: string | null;
  latestVersion?: string | null;
}

function readActiveTheme(): "dark" | "light" {
  if (typeof document === "undefined") return "dark";
  const attr = document.documentElement.getAttribute("data-theme");
  if (attr === "light" || attr === "dark") return attr;
  try {
    const saved = localStorage.getItem("yorozuya-theme");
    if (saved === "light" || saved === "dark") return saved;
  } catch {
    // ignore
  }
  return "dark";
}

function persistTheme(next: "dark" | "light") {
  document.documentElement.setAttribute("data-theme", next);
  try {
    localStorage.setItem("yorozuya-theme", next);
  } catch {
    // ignore storage errors in restricted WebViews
  }
  try {
    document.cookie = `yorozuya-theme=${next}; path=/; max-age=31536000; SameSite=Lax`;
  } catch {
    // ignore cookie errors
  }
  window.dispatchEvent(new CustomEvent("yorozuya-theme-change", { detail: next }));
}

export function PortalNav({ active = "home", downloadHref, latestVersion }: PortalNavProps) {
  const pathname = usePathname();
  const [theme, setTheme] = useState<"dark" | "light">("dark");

  useEffect(() => {
    const sync = () => {
      const current = readActiveTheme();
      setTheme(current);
      // 确保 DOM 属性与存储一致，防止客户端路由切换后被重置
      if (document.documentElement.getAttribute("data-theme") !== current) {
        document.documentElement.setAttribute("data-theme", current);
      }
    };
    sync();

    const onThemeEvent = (ev: Event) => {
      const next = (ev as CustomEvent<"dark" | "light">).detail;
      if (next === "light" || next === "dark") setTheme(next);
    };
    const onStorage = (ev: StorageEvent) => {
      if (ev.key === "yorozuya-theme" && (ev.newValue === "light" || ev.newValue === "dark")) {
        document.documentElement.setAttribute("data-theme", ev.newValue);
        setTheme(ev.newValue);
      }
    };

    window.addEventListener("yorozuya-theme-change", onThemeEvent);
    window.addEventListener("storage", onStorage);
    return () => {
      window.removeEventListener("yorozuya-theme-change", onThemeEvent);
      window.removeEventListener("storage", onStorage);
    };
  }, [pathname]);

  const toggleTheme = () => {
    const next = theme === "dark" ? "light" : "dark";
    setTheme(next);
    persistTheme(next);
  };

  const handleSameRouteClick = (targetPath: string) => (e: React.MouseEvent<HTMLAnchorElement>) => {
    if (pathname === targetPath) {
      e.preventDefault();
      window.scrollTo({ top: 0, behavior: "smooth" });
      if (window.location.hash) {
        window.history.replaceState(null, "", targetPath);
      }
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
        <Link
          href="/"
          onClick={handleSameRouteClick("/")}
          title={pathname === "/" ? "回到页面顶部" : "返回万事屋首页"}
          className="brand-link inline-flex items-center gap-2.5 rounded-lg py-1"
        >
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
          <Link href="/#tryout" className="nav-link">
            贴边划译
          </Link>
          <Link href="/#pocket" className="nav-link">
            出示卡与小工具
          </Link>
          <Link href="/#ai" className="nav-link">
            AI 自定义
          </Link>
          <Link
            href="/changelog"
            onClick={handleSameRouteClick("/changelog")}
            data-active={active === "changelog"}
            className="nav-link"
          >
            更新日志
          </Link>
          <Link
            href="/faq"
            onClick={handleSameRouteClick("/faq")}
            data-active={active === "faq"}
            className="nav-link"
          >
            FAQ
          </Link>
          <a href="/app/" className="nav-link">
            Web 版
          </a>
        </nav>

        <div className="flex items-center gap-2 sm:gap-2.5">
          <Link
            href="/changelog"
            onClick={handleSameRouteClick("/changelog")}
            data-active={active === "changelog"}
            className="nav-link px-1 text-xs md:hidden"
          >
            更新日志
          </Link>

          <a
            href={GITHUB_REPO_URL}
            target="_blank"
            rel="noopener noreferrer"
            aria-label="在 GitHub 查看万事屋开源仓库"
            title="GitHub 开源仓库"
            className="icon-control inline-flex h-8 w-8 items-center justify-center rounded-full border"
          >
            <GithubMark className="h-3.5 w-3.5" />
          </a>

          <button
            type="button"
            onClick={toggleTheme}
            aria-label={theme === "dark" ? "切换为和纸浅色主题" : "切换为夜喫茶深色主题"}
            title={theme === "dark" ? "切换为浅色" : "切换为深色"}
            className="icon-control inline-flex h-8 w-8 items-center justify-center rounded-full border"
          >
            {theme === "dark" ? <Sun className="h-3.5 w-3.5" /> : <Moon className="h-3.5 w-3.5" />}
          </button>

          <Link href="/admin" className="nav-muted-link hidden px-1.5 text-[13px] sm:inline-block">
            控制台
          </Link>

          {downloadHref ? (
            <a
              href={downloadHref}
              className="inline-flex h-8 items-center rounded-full px-3.5 text-xs font-semibold transition-[opacity,transform] hover:opacity-90 active:scale-[0.96] sm:h-[34px] sm:px-4 sm:text-[13px]"
              style={{ backgroundColor: "var(--cta-bg)", color: "var(--cta-ink)" }}
            >
              {latestVersion ? `下载 v${latestVersion}` : "下载 Android"}
            </a>
          ) : (
            <Link
              href="/changelog"
              className="inline-flex h-8 items-center rounded-full px-3.5 text-xs font-semibold transition-[opacity,transform] hover:opacity-90 active:scale-[0.96] sm:h-[34px] sm:px-4 sm:text-[13px]"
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
