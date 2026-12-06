import type { Metadata } from "next";
import { cookies } from "next/headers";
import "./globals.css";

export const metadata: Metadata = {
  title: "万事屋 Yorozuya · 在日生活随身工具箱",
  description:
    "Android 本地优先日语生活工具箱：屏幕贴边划译、全屏日语出示卡、三币种汇率与和历换算、拍照读信与离线录音转写，支持自备模型与 AI 自造小工具。",
  icons: {
    icon: "/brand/app-icon.png",
    apple: "/brand/app-icon.png",
  },
};

const THEME_INIT_SCRIPT = `
(function () {
  try {
    var saved = localStorage.getItem("yorozuya-theme");
    var m = document.cookie.match(/(?:^|;\\s*)yorozuya-theme=(light|dark)/);
    var resolved = (saved === "light" || saved === "dark") ? saved : (m ? m[1] : null);
    if (resolved) {
      document.documentElement.setAttribute("data-theme", resolved);
      if (!m || m[1] !== resolved) {
        document.cookie = "yorozuya-theme=" + resolved + "; path=/; max-age=31536000; SameSite=Lax";
      }
    }
  } catch (e) {}
})();
`;

export default async function RootLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  const cookieStore = await cookies();
  const cookieTheme = cookieStore.get("yorozuya-theme")?.value;
  const initialTheme: "dark" | "light" = cookieTheme === "light" ? "light" : "dark";

  return (
    <html lang="zh-CN" data-theme={initialTheme} suppressHydrationWarning>
      <head>
        <script dangerouslySetInnerHTML={{ __html: THEME_INIT_SCRIPT }} />
      </head>
      <body className="min-h-screen antialiased">{children}</body>
    </html>
  );
}
