import tailwindcss from "@tailwindcss/vite";
import react from "@vitejs/plugin-react";
import { defineConfig } from "vite";
import { VitePWA } from "vite-plugin-pwa";

const rawBase = process.env.VITE_BASE_PATH?.trim() || "/app/";
const normalizedBase = rawBase.endsWith("/") ? rawBase : `${rawBase}/`;

export default defineConfig({
  base: normalizedBase,
  plugins: [
    react(),
    tailwindcss(),
    VitePWA({
      registerType: "autoUpdate",
      includeAssets: ["favicon.svg"],
      manifest: {
        name: "Yorozuya 万事屋",
        short_name: "Yorozuya",
        description: "面向在日生活场景的多模态 AI 工具箱（Local-First · BYOK · E2EE 同步）",
        theme_color: "#141210",
        background_color: "#141210",
        display: "standalone",
        start_url: normalizedBase,
        scope: normalizedBase,
        icons: [
          {
            src: `${normalizedBase}favicon.svg`,
            sizes: "any",
            type: "image/svg+xml",
          },
        ],
      },
      workbox: {
        globPatterns: ["**/*.{js,css,html,svg,png,woff2}"],
        navigateFallback: `${normalizedBase}index.html`,
      },
    }),
  ],
  server: {
    port: 5173,
  },
});
