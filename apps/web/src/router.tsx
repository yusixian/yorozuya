import {
  Link,
  Outlet,
  createRootRoute,
  createRoute,
  createRouter,
  useRouterState,
} from "@tanstack/react-router";
import {
  BookOpen,
  Compass,
  Headphones,
  MessageSquare,
  ScanEye,
  Settings,
  ShieldCheck,
} from "lucide-react";
import { useEffect } from "react";
import { getThemeSetting, seedDemoDataIfEmpty } from "./lib/db";
import { AskPage } from "./pages/AskPage";
import { AudioPage } from "./pages/AudioPage";
import { PocketPage } from "./pages/PocketPage";
import { RecordsPage } from "./pages/RecordsPage";
import { SettingsPage } from "./pages/SettingsPage";
import { VaultPage } from "./pages/VaultPage";
import { VisionPage } from "./pages/VisionPage";

const NAV_ITEMS = [
  { to: "/", label: "记录本", icon: BookOpen },
  { to: "/vision", label: "识图解读", icon: ScanEye },
  { to: "/ask", label: "万事问", icon: MessageSquare },
  { to: "/vault", label: "证件地址夹", icon: ShieldCheck },
  { to: "/pocket", label: "离线工具箱", icon: Compass },
  { to: "/audio", label: "录音整理", icon: Headphones },
  { to: "/settings", label: "设置与同步", icon: Settings },
] as const;

function RootLayout() {
  const pathname = useRouterState({ select: (s) => s.location.pathname });

  useEffect(() => {
    void (async () => {
      const theme = await getThemeSetting();
      document.documentElement.setAttribute("data-theme", theme);
      await seedDemoDataIfEmpty();
    })();
  }, []);

  return (
    <div className="flex h-full w-full flex-col md:flex-row">
      {/* Desktop Left Rail */}
      <nav className="flex shrink-0 items-center justify-between border-b border-[var(--border-hairline)] bg-[var(--bg-surface)] px-3 py-2 md:w-56 md:flex-col md:items-stretch md:justify-start md:border-r md:border-b-0 md:px-3 md:py-5">
        <div className="flex items-center gap-2.5 px-2 md:mb-6">
          <div className="flex h-8 w-8 items-center justify-center rounded-xl border border-[var(--accent-primary)]/50 bg-[var(--bg-canvas)] text-sm font-bold text-[var(--accent-primary)]">
            万
          </div>
          <div className="hidden md:block">
            <div className="text-sm font-bold tracking-tight">Yorozuya</div>
            <div className="text-[10px] text-[var(--ink-muted)]">万事屋 · Web 工作台</div>
          </div>
        </div>

        <div className="flex gap-1 overflow-x-auto md:flex-col">
          {NAV_ITEMS.map((item) => {
            const Icon = item.icon;
            const active =
              item.to === "/" ? pathname === "/" : pathname.startsWith(item.to);
            return (
              <Link
                key={item.to}
                to={item.to}
                className={`flex items-center gap-2.5 rounded-xl px-3 py-2 text-xs font-medium whitespace-nowrap transition ${
                  active
                    ? "bg-[var(--accent-primary)] text-[var(--accent-primary-ink)]"
                    : "text-[var(--ink-secondary)] hover:bg-[var(--bg-elevated)] hover:text-[var(--ink-primary)]"
                }`}
              >
                <Icon className="h-4 w-4 shrink-0" />
                <span>{item.label}</span>
              </Link>
            );
          })}
        </div>
      </nav>

      {/* Main Content */}
      <main className="min-h-0 min-w-0 flex-1 overflow-hidden">
        <Outlet />
      </main>
    </div>
  );
}

const rootRoute = createRootRoute({ component: RootLayout });

const recordsRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: "/",
  component: RecordsPage,
});

const visionRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: "/vision",
  component: VisionPage,
});

const askRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: "/ask",
  component: AskPage,
});

const vaultRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: "/vault",
  component: VaultPage,
});

const pocketRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: "/pocket",
  component: PocketPage,
});

const audioRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: "/audio",
  component: AudioPage,
});

const settingsRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: "/settings",
  component: SettingsPage,
});

const routeTree = rootRoute.addChildren([
  recordsRoute,
  visionRoute,
  askRoute,
  vaultRoute,
  pocketRoute,
  audioRoute,
  settingsRoute,
]);

const rawBase = import.meta.env.BASE_URL || "/";
const routerBasepath = rawBase.length > 1 ? rawBase.replace(/\/+$/, "") : "/";

export const router = createRouter({
  routeTree,
  basepath: routerBasepath,
});

declare module "@tanstack/react-router" {
  interface Register {
    router: typeof router;
  }
}
