import {
  E2eeSyncClient,
  decodeRecoveryKey,
  encodeRecoveryKey,
  generateSyncMasterKey,
  generateUuidV7,
  redactSecret,
  type ProviderProfile,
  type ProviderProtocol,
} from "@yorozuya/core";
import { useLiveQuery } from "dexie-react-hooks";
import {
  Cloud,
  Copy,
  KeyRound,
  Moon,
  Plus,
  QrCode,
  RefreshCw,
  Sun,
  Trash2,
} from "lucide-react";
import QRCode from "qrcode";
import { useEffect, useState } from "react";
import {
  getPortalSession,
  getStoredSmk,
  getThemeSetting,
  runFullE2eeSync,
  savePortalSession,
  saveStoredSmk,
  saveThemeSetting,
  webDb,
  type PortalSessionState,
  type ThemeName,
} from "../lib/db";

export function SettingsPage() {
  const providers = useLiveQuery(() => webDb.providers.toArray(), [], []);

  const [theme, setTheme] = useState<ThemeName>("yoru-kissa");
  const [session, setSession] = useState<PortalSessionState | null>(null);
  const [recoveryKeyDisplay, setRecoveryKeyDisplay] = useState<string | null>(null);
  const [importRecoveryInput, setImportRecoveryInput] = useState("");
  const [syncStatus, setSyncStatus] = useState<string | null>(null);
  const [syncing, setSyncing] = useState(false);

  // Portal pair-code login (defaults to same-origin when hosted at https://<domain>/app)
  const defaultPortalOrigin =
    (import.meta.env.VITE_DEFAULT_PORTAL_URL as string | undefined)?.trim() ||
    (typeof window !== "undefined" && window.location.port !== "5173"
      ? window.location.origin
      : "http://localhost:3000");
  const [portalUrl, setPortalUrl] = useState(defaultPortalOrigin);
  const [pairCode, setPairCode] = useState("");
  const [portalMsg, setPortalMsg] = useState<string | null>(null);

  // ECDH Key Handoff (Receiver)
  const [handoffQr, setHandoffQr] = useState<string | null>(null);
  const [handoffCode, setHandoffCode] = useState<string | null>(null);
  const [handoffPrivKey, setHandoffPrivKey] = useState<CryptoKey | null>(null);

  // New BYOK Provider form
  const [pName, setPName] = useState("");
  const [pProtocol, setPProtocol] = useState<ProviderProtocol>("openai_compatible");
  const [pBaseUrl, setPBaseUrl] = useState("https://api.openai.com/v1");
  const [pModel, setPModel] = useState("gpt-4o-mini");
  const [pApiKey, setPApiKey] = useState("");
  const [pUseProxy, setPUseProxy] = useState(false);

  useEffect(() => {
    void (async () => {
      setTheme(await getThemeSetting());
      const sess = await getPortalSession();
      setSession(sess);
      if (sess?.portalBaseUrl) setPortalUrl(sess.portalBaseUrl);
      const smk = await getStoredSmk();
      if (smk) setRecoveryKeyDisplay(encodeRecoveryKey(smk));
    })();
  }, []);

  const handleToggleTheme = async (next: ThemeName) => {
    setTheme(next);
    await saveThemeSetting(next);
  };

  const handleAddProvider = async () => {
    if (!pName.trim() || !pBaseUrl.trim() || !pModel.trim()) return;
    const isFirst = providers.length === 0;
    const profile: ProviderProfile = {
      id: generateUuidV7(),
      name: pName.trim(),
      protocol: pProtocol,
      baseUrl: pBaseUrl.trim(),
      defaultModel: pModel.trim(),
      apiKey: pApiKey.trim(),
      usePortalProxy: pUseProxy,
      isDefault: isFirst,
      updatedAt: new Date().toISOString(),
    };
    await webDb.providers.add(profile);
    setPName("");
    setPApiKey("");
  };

  const handleSetDefaultProvider = async (id: string) => {
    for (const p of providers) {
      await webDb.providers.update(p.id, { isDefault: p.id === id });
    }
  };

  const handlePairLogin = async () => {
    setPortalMsg(null);
    try {
      const clean = portalUrl.trim().replace(/\/+$/, "");
      const res = await fetch(`${clean}/api/v1/auth/pair-exchange`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ code: pairCode.trim(), deviceName: "Yorozuya Web" }),
      });
      if (!res.ok) {
        const text = await res.text();
        throw new Error(text || `HTTP ${res.status}`);
      }
      const data = (await res.json()) as {
        token: string;
        user: { id: string; name: string; email: string };
      };
      const next: PortalSessionState = {
        portalBaseUrl: clean,
        bearerToken: data.token,
        userId: data.user.id,
        userName: data.user.name,
        userEmail: data.user.email,
      };
      await savePortalSession(next);
      setSession(next);
      setPairCode("");
      setPortalMsg(`已连接 Portal：${data.user.name} (${data.user.email})`);
    } catch (err) {
      setPortalMsg(err instanceof Error ? `配对失败：${err.message}` : "配对失败");
    }
  };

  const handleLogoutPortal = async () => {
    await savePortalSession(null);
    setSession(null);
    setPortalMsg("已断开 Portal 连接（本地数据不受影响）");
  };

  const handleGenerateSmk = async () => {
    const smk = generateSyncMasterKey();
    await saveStoredSmk(smk);
    setRecoveryKeyDisplay(encodeRecoveryKey(smk));
    setSyncStatus("已生成新的 256-bit E2EE 同步主密钥，请务必备份 Recovery Key。");
  };

  const handleImportRecovery = async () => {
    try {
      const smk = decodeRecoveryKey(importRecoveryInput);
      await saveStoredSmk(smk);
      setRecoveryKeyDisplay(encodeRecoveryKey(smk));
      setImportRecoveryInput("");
      setSyncStatus("Recovery Key 导入成功，已解锁本机 E2EE 同步。");
    } catch (err) {
      setSyncStatus(err instanceof Error ? err.message : "Recovery Key 格式错误");
    }
  };

  const handleStartReceiverHandoff = async () => {
    const started = await E2eeSyncClient.startReceiverHandoff();
    setHandoffCode(started.handoffCode);
    setHandoffPrivKey(started.privateKey);
    const qrPayload = JSON.stringify({
      type: "yorozuya_e2ee_handoff_v1",
      code: started.handoffCode,
      pub: started.publicKeyX963Base64,
    });
    const dataUrl = await QRCode.toDataURL(qrPayload, { width: 220, margin: 1 });
    setHandoffQr(dataUrl);
  };

  const handleClaimHandoff = async () => {
    if (!session || !handoffCode || !handoffPrivKey) return;
    try {
      const smk = await E2eeSyncClient.claimKeyHandoff({
        portalBaseUrl: session.portalBaseUrl,
        bearerToken: session.bearerToken,
        handoffCode,
        receiverPrivateKey: handoffPrivKey,
      });
      await saveStoredSmk(smk);
      setRecoveryKeyDisplay(encodeRecoveryKey(smk));
      setHandoffQr(null);
      setHandoffCode(null);
      setSyncStatus("已通过 ECDH P-256 安全接收主密钥，现在可以立即同步！");
    } catch (err) {
      setSyncStatus(err instanceof Error ? err.message : "领取失败");
    }
  };

  const handleSyncNow = async () => {
    setSyncing(true);
    setSyncStatus(null);
    try {
      const res = await runFullE2eeSync();
      setSyncStatus(`同步完成：拉取 ${res.pulled} 条密文，推送 ${res.pushed} 条密文（cursor=${res.cursor}）`);
    } catch (err) {
      setSyncStatus(err instanceof Error ? err.message : "同步失败");
    } finally {
      setSyncing(false);
    }
  };

  return (
    <div className="h-full overflow-y-auto bg-[var(--bg-canvas)] p-6">
      <div className="mx-auto max-w-4xl space-y-6">
        <header>
          <h1 className="text-lg font-semibold">设置、BYOK 与 E2EE 端到端加密同步</h1>
          <p className="text-xs text-[var(--ink-secondary)]">
            Local-First 纯前端工作台：默认纯本地 IndexedDB 运行；接入 Portal 后启用零知识密文同步与可选无状态 CORS 代理。
          </p>
        </header>

        {/* Theme */}
        <section className="rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-5">
          <h2 className="mb-3 text-sm font-semibold">外观主题</h2>
          <div className="flex gap-3">
            <button
              type="button"
              onClick={() => void handleToggleTheme("yoru-kissa")}
              className={`inline-flex items-center gap-2 rounded-xl border px-4 py-2.5 text-xs font-medium ${
                theme === "yoru-kissa"
                  ? "border-[var(--accent-primary)] bg-[var(--bg-elevated)] text-[var(--accent-primary)]"
                  : "border-[var(--border-hairline)]"
              }`}
            >
              <Moon className="h-4 w-4" />
              Yoru-Kissa（夜喫茶 · 暗色）
            </button>
            <button
              type="button"
              onClick={() => void handleToggleTheme("kinari-washi")}
              className={`inline-flex items-center gap-2 rounded-xl border px-4 py-2.5 text-xs font-medium ${
                theme === "kinari-washi"
                  ? "border-[var(--accent-primary)] bg-[var(--bg-elevated)] text-[var(--accent-primary)]"
                  : "border-[var(--border-hairline)]"
              }`}
            >
              <Sun className="h-4 w-4" />
              Kinari-Washi（生成和纸 · 亮色）
            </button>
          </div>
        </section>

        {/* BYOK Providers */}
        <section className="rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-5">
          <h2 className="mb-3 text-sm font-semibold">AI 供应商配置（BYOK）</h2>
          <div className="space-y-2">
            {providers.map((p) => (
              <div
                key={p.id}
                className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-4 py-3"
              >
                <div>
                  <div className="flex items-center gap-2 text-sm font-medium">
                    {p.name}
                    {p.isDefault && (
                      <span className="rounded bg-[var(--accent-primary)]/20 px-1.5 py-0.5 text-[10px] text-[var(--accent-primary)]">
                        默认
                      </span>
                    )}
                    {p.usePortalProxy && (
                      <span className="rounded bg-[var(--bg-subtle)] px-1.5 py-0.5 text-[10px] text-[var(--ink-secondary)]">
                        Portal 代理
                      </span>
                    )}
                  </div>
                  <div className="text-xs text-[var(--ink-muted)]">
                    {p.protocol} · {p.defaultModel} · {redactSecret(p.apiKey ?? "") || "云端托管"}
                  </div>
                </div>
                <div className="flex items-center gap-2">
                  {!p.isDefault && (
                    <button
                      type="button"
                      onClick={() => void handleSetDefaultProvider(p.id)}
                      className="rounded-lg border border-[var(--border-hairline)] px-2.5 py-1 text-xs"
                    >
                      设为默认
                    </button>
                  )}
                  <button
                    type="button"
                    onClick={() => void webDb.providers.delete(p.id)}
                    className="rounded-lg p-1.5 text-[var(--ink-muted)] hover:text-[var(--status-danger)]"
                  >
                    <Trash2 className="h-4 w-4" />
                  </button>
                </div>
              </div>
            ))}
          </div>

          <div className="mt-4 grid gap-2.5 sm:grid-cols-2">
            <input
              value={pName}
              onChange={(e) => setPName(e.target.value)}
              placeholder="名称（如：Gemini Flash / OpenAI）"
              className="rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-3 py-2 text-xs"
            />
            <select
              value={pProtocol}
              onChange={(e) => {
                const next = e.target.value as ProviderProtocol;
                setPProtocol(next);
                if (next === "gemini_native") {
                  setPBaseUrl("https://generativelanguage.googleapis.com");
                  setPModel("gemini-2.5-flash");
                } else {
                  setPBaseUrl("https://api.openai.com/v1");
                  setPModel("gpt-4o-mini");
                }
              }}
              className="rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-3 py-2 text-xs"
            >
              <option value="openai_compatible">OpenAI 兼容协议</option>
              <option value="gemini_native">Gemini 原生协议</option>
            </select>
            <input
              value={pBaseUrl}
              onChange={(e) => setPBaseUrl(e.target.value)}
              placeholder="Base URL"
              className="rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-3 py-2 text-xs"
            />
            <input
              value={pModel}
              onChange={(e) => setPModel(e.target.value)}
              placeholder="默认模型名"
              className="rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-3 py-2 text-xs"
            />
            <input
              type="password"
              value={pApiKey}
              onChange={(e) => setPApiKey(e.target.value)}
              placeholder="API Key（仅存本机 IndexedDB）"
              className="rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-3 py-2 text-xs sm:col-span-2"
            />
          </div>
          <label className="mt-2.5 flex items-center gap-2 text-xs text-[var(--ink-secondary)]">
            <input
              type="checkbox"
              checked={pUseProxy}
              onChange={(e) => setPUseProxy(e.target.checked)}
            />
            经已连接的 Portal 无状态转发（不落盘 Key，解决浏览器 CORS 限制）
          </label>
          <button
            type="button"
            onClick={() => void handleAddProvider()}
            className="mt-3 inline-flex items-center gap-1.5 rounded-xl bg-[var(--accent-primary)] px-4 py-2 text-xs font-semibold text-[var(--accent-primary-ink)]"
          >
            <Plus className="h-4 w-4" />
            添加供应商
          </button>
        </section>

        {/* Portal & E2EE Sync */}
        <section className="space-y-4 rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-5">
          <div className="flex items-center justify-between">
            <h2 className="flex items-center gap-2 text-sm font-semibold">
              <Cloud className="h-4 w-4 text-[var(--accent-primary)]" />
              Portal 连接与端到端加密同步（E2EE）
            </h2>
            {session && (
              <button
                type="button"
                onClick={() => void handleLogoutPortal()}
                className="text-xs text-[var(--status-danger)] hover:underline"
              >
                断开连接
              </button>
            )}
          </div>

          {session ? (
            <div className="rounded-xl bg-[var(--bg-canvas)] p-3 text-xs text-[var(--ink-secondary)]">
              已登录：<b>{session.userName}</b>（{session.userEmail}） · {session.portalBaseUrl}
            </div>
          ) : (
            <div className="grid gap-2.5 sm:grid-cols-3">
              <input
                value={portalUrl}
                onChange={(e) => setPortalUrl(e.target.value)}
                placeholder="Portal 地址（如 https://portal.example.com）"
                className="rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-3 py-2 text-xs sm:col-span-2"
              />
              <div className="flex gap-2">
                <input
                  value={pairCode}
                  onChange={(e) => setPairCode(e.target.value)}
                  placeholder="6 位配对码"
                  className="w-full rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-3 py-2 text-xs"
                />
                <button
                  type="button"
                  onClick={() => void handlePairLogin()}
                  className="shrink-0 rounded-xl bg-[var(--accent-primary)] px-3 py-2 text-xs font-semibold text-[var(--accent-primary-ink)]"
                >
                  配对
                </button>
              </div>
            </div>
          )}
          {portalMsg && <p className="text-xs text-[var(--ink-secondary)]">{portalMsg}</p>}

          <div className="border-t border-[var(--border-hairline)] pt-4">
            <div className="mb-2 flex items-center justify-between">
              <span className="flex items-center gap-1.5 text-xs font-semibold">
                <KeyRound className="h-4 w-4 text-[var(--accent-primary)]" />
                E2EE 同步主密钥（AES-256-GCM + HKDF-SHA256）
              </span>
              <div className="flex gap-2">
                <button
                  type="button"
                  onClick={() => void handleGenerateSmk()}
                  className="rounded-lg border border-[var(--border-hairline)] px-2.5 py-1 text-xs"
                >
                  生成新密钥
                </button>
                <button
                  type="button"
                  onClick={() => void handleStartReceiverHandoff()}
                  className="inline-flex items-center gap-1 rounded-lg border border-[var(--border-hairline)] px-2.5 py-1 text-xs"
                >
                  <QrCode className="h-3.5 w-3.5" />
                  扫码从旧设备接力
                </button>
              </div>
            </div>

            {recoveryKeyDisplay && (
              <div className="flex items-center justify-between gap-2 rounded-xl bg-[var(--bg-canvas)] p-3">
                <code className="break-all text-xs text-[var(--accent-primary)]">
                  {recoveryKeyDisplay}
                </code>
                <button
                  type="button"
                  onClick={() => void navigator.clipboard.writeText(recoveryKeyDisplay)}
                  className="shrink-0 rounded-lg p-1.5 text-[var(--ink-secondary)] hover:text-[var(--ink-primary)]"
                  title="复制 Recovery Key"
                >
                  <Copy className="h-4 w-4" />
                </button>
              </div>
            )}

            {handoffQr && handoffCode && (
              <div className="mt-3 flex flex-col items-center gap-2 rounded-xl border border-[var(--accent-primary)]/40 bg-[var(--bg-canvas)] p-4">
                <img src={handoffQr} alt="ECDH Handoff QR" className="h-44 w-44 rounded-lg bg-white p-2" />
                <div className="font-mono text-sm font-bold">配对确认码：{handoffCode}</div>
                <p className="text-xs text-[var(--ink-muted)]">
                  用已同步的手机或 Mac 扫码授权后，点击下方按钮即可自动解密接收主密钥：
                </p>
                <button
                  type="button"
                  onClick={() => void handleClaimHandoff()}
                  className="rounded-xl bg-[var(--accent-primary)] px-4 py-2 text-xs font-semibold text-[var(--accent-primary-ink)]"
                >
                  领取已授权主密钥
                </button>
              </div>
            )}

            <div className="mt-3 flex gap-2">
              <input
                value={importRecoveryInput}
                onChange={(e) => setImportRecoveryInput(e.target.value)}
                placeholder="或粘贴已有 Recovery Key（YORO-XXXX-...）恢复"
                className="flex-1 rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-3 py-2 text-xs"
              />
              <button
                type="button"
                onClick={() => void handleImportRecovery()}
                className="rounded-xl border border-[var(--border-hairline)] px-3.5 py-2 text-xs"
              >
                导入
              </button>
            </div>

            <div className="mt-4 flex items-center gap-3">
              <button
                type="button"
                disabled={syncing || !session || !recoveryKeyDisplay}
                onClick={() => void handleSyncNow()}
                className="inline-flex items-center gap-1.5 rounded-xl bg-[var(--accent-primary)] px-4 py-2.5 text-xs font-semibold text-[var(--accent-primary-ink)] disabled:opacity-50"
              >
                <RefreshCw className={`h-4 w-4 ${syncing ? "animate-spin" : ""}`} />
                {syncing ? "正在加密同步..." : "立即执行 E2EE 双向同步"}
              </button>
              {syncStatus && <span className="text-xs text-[var(--ink-secondary)]">{syncStatus}</span>}
            </div>
          </div>
        </section>
      </div>
    </div>
  );
}
