import type { Metadata } from "next";
import "./globals.css";

export const metadata: Metadata = {
  title: "万事屋 Yorozuya · 在日生活本地优先 Android 工具箱",
  description:
    "贴边磁吸划译屏幕文字、拍照拆解日文公文、端侧离线日语同传与 7 项断网生活工具。密钥留在本机，家人用 6 位口令 5 秒配好。",
};

const THEME_INIT_SCRIPT = `
(function () {
  try {
    var saved = localStorage.getItem("yorozuya-theme");
    if (saved === "light" || saved === "dark") {
      document.documentElement.setAttribute("data-theme", saved);
    } else {
      document.documentElement.setAttribute("data-theme", "dark");
    }
  } catch (e) {
    document.documentElement.setAttribute("data-theme", "dark");
  }
})();
`;

export default function RootLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  return (
    <html lang="zh-CN" data-theme="dark" suppressHydrationWarning>
      <head>
        <script dangerouslySetInnerHTML={{ __html: THEME_INIT_SCRIPT }} />
      </head>
      <body className="min-h-screen antialiased">{children}</body>
    </html>
  );
}
