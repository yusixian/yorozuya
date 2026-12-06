import type { Metadata } from "next";
import "./globals.css";

export const metadata: Metadata = {
  title: "万事屋 Yorozuya · 在日生活多模态 AI 工具箱",
  description:
    "本地优先的日本生活随身 AI 助手：拍照秒懂公文账单、长录音离线日语识别与双语同传、屏幕悬浮翻译、便携离线工具箱。",
};

export default function RootLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  return (
    <html lang="zh-CN">
      <body className="min-h-screen bg-[#141210] text-[#F4EFE6] antialiased">
        {children}
      </body>
    </html>
  );
}
