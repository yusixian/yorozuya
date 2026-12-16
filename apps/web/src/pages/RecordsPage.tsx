import {
  generateUuidV7,
  streamAiCompletion,
  type RecordItem,
  type ToolKind,
} from "@yorozuya/core";
import { useLiveQuery } from "dexie-react-hooks";
import {
  Download,
  FileText,
  Pin,
  Search,
  Send,
  Trash2,
} from "lucide-react";
import { useMemo, useState } from "react";
import { MarkdownView } from "../components/MarkdownView";
import { getPortalSession, webDb } from "../lib/db";

const TOOL_LABELS: Record<string, string> = {
  all: "全部",
  vision: "识图解读",
  ask: "万事问",
  audio: "录音纪要",
};

export function RecordsPage() {
  const records = useLiveQuery(
    () =>
      webDb.records
        .filter((r) => !r.deletedAt)
        .reverse()
        .sortBy("updatedAt"),
    [],
    [],
  );
  const providers = useLiveQuery(() => webDb.providers.toArray(), [], []);

  const [query, setQuery] = useState("");
  const [filterTool, setFilterTool] = useState<string>("all");
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [followUp, setFollowUp] = useState("");
  const [sending, setSending] = useState(false);
  const [streamDraft, setStreamDraft] = useState("");
  const [error, setError] = useState<string | null>(null);

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase();
    return records
      .filter((r) => (filterTool === "all" ? true : r.toolType === (filterTool as ToolKind)))
      .filter((r) => {
        if (!q) return true;
        return (
          r.title.toLowerCase().includes(q) ||
          r.summary.toLowerCase().includes(q) ||
          r.markdownResult.toLowerCase().includes(q) ||
          r.tags.some((t) => t.toLowerCase().includes(q))
        );
      })
      .sort((a, b) => Number(Boolean(b.pinned)) - Number(Boolean(a.pinned)));
  }, [records, query, filterTool]);

  const selected: RecordItem | undefined =
    filtered.find((r) => r.id === selectedId) ?? filtered[0];

  const handleTogglePin = async (rec: RecordItem) => {
    await webDb.records.update(rec.id, {
      pinned: !rec.pinned,
      updatedAt: new Date().toISOString(),
    });
  };

  const handleSoftDelete = async (rec: RecordItem) => {
    const now = new Date().toISOString();
    await webDb.records.update(rec.id, {
      deletedAt: now,
      updatedAt: now,
    });
    if (selectedId === rec.id) setSelectedId(null);
  };

  const handleExportMarkdown = (rec: RecordItem) => {
    const blob = new Blob([`# ${rec.title}\n\n${rec.markdownResult}\n`], {
      type: "text/markdown;charset=utf-8",
    });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = `${rec.title.slice(0, 40).replace(/[^\w\u4e00-\u9fa5-]+/g, "_")}.md`;
    a.click();
    URL.revokeObjectURL(url);
  };

  const handleFollowUp = async () => {
    if (!selected || !followUp.trim() || sending) return;
    const provider = providers.find((p) => p.isDefault) ?? providers[0];
    if (!provider) {
      setError("请先在「设置」中配置至少一个 AI 供应商（BYOK 或 Portal 托管）");
      return;
    }

    setError(null);
    setSending(true);
    setStreamDraft("");
    const question = followUp.trim();
    setFollowUp("");

    try {
      const session = await getPortalSession();
      const history = [
        {
          role: "assistant" as const,
          text: selected.markdownResult,
        },
        ...selected.turns.map((t) => ({ role: t.role, text: t.content })),
        { role: "user" as const, text: question },
      ];

      const res = await streamAiCompletion({
        provider,
        messages: history,
        portalBaseUrl: session?.portalBaseUrl,
        portalBearerToken: session?.bearerToken,
        onDelta: (delta) => setStreamDraft((prev) => prev + delta),
      });

      const now = new Date().toISOString();
      const nextTurns = [
        ...selected.turns,
        { id: generateUuidV7(), role: "user" as const, content: question, createdAt: now },
        {
          id: generateUuidV7(),
          role: "assistant" as const,
          content: res.text,
          createdAt: now,
          model: res.model,
        },
      ];
      await webDb.records.update(selected.id, {
        turns: nextTurns,
        updatedAt: now,
      });
    } catch (err) {
      setError(err instanceof Error ? err.message : "追问请求失败");
    } finally {
      setSending(false);
      setStreamDraft("");
    }
  };

  return (
    <div className="flex h-full min-h-0 flex-col md:flex-row">
      {/* Left list pane */}
      <aside className="flex w-full shrink-0 flex-col border-b border-[var(--border-hairline)] bg-[var(--bg-surface)] md:w-84 md:border-r md:border-b-0">
        <div className="space-y-3 border-b border-[var(--border-hairline)] p-4">
          <div className="flex items-center justify-between">
            <h1 className="text-base font-semibold">记录本（Omnibook）</h1>
            <span className="rounded-full bg-[var(--bg-subtle)] px-2.5 py-0.5 text-xs text-[var(--ink-secondary)]">
              {filtered.length} 条
            </span>
          </div>
          <div className="relative">
            <Search className="pointer-events-none absolute top-2.5 left-3 h-4 w-4 text-[var(--ink-muted)]" />
            <input
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="搜索公文、问答、标签..."
              className="w-full rounded-lg border border-[var(--border-hairline)] bg-[var(--bg-canvas)] py-2 pr-3 pl-9 text-sm text-[var(--ink-primary)] outline-none focus:border-[var(--accent-primary)]"
            />
          </div>
          <div className="flex flex-wrap gap-1.5">
            {Object.entries(TOOL_LABELS).map(([key, label]) => (
              <button
                key={key}
                type="button"
                onClick={() => setFilterTool(key)}
                className={`rounded-md px-2.5 py-1 text-xs font-medium transition ${
                  filterTool === key
                    ? "bg-[var(--accent-primary)] text-[var(--accent-primary-ink)]"
                    : "bg-[var(--bg-elevated)] text-[var(--ink-secondary)] hover:text-[var(--ink-primary)]"
                }`}
              >
                {label}
              </button>
            ))}
          </div>
        </div>

        <div className="flex-1 overflow-y-auto p-2">
          {filtered.length === 0 ? (
            <div className="flex flex-col items-center justify-center px-4 py-14 text-center text-sm text-[var(--ink-muted)]">
              <FileText className="mb-2 h-8 w-8 opacity-50" />
              <p>暂无记录</p>
              <p className="mt-1 text-xs">去「识图解读」「万事问」或「录音整理」创建第一条记录，或在设置中开启 E2EE 同步拉取手机端记录。</p>
            </div>
          ) : (
            <div className="space-y-1.5">
              {filtered.map((rec) => {
                const active = selected?.id === rec.id;
                return (
                  <button
                    key={rec.id}
                    type="button"
                    onClick={() => setSelectedId(rec.id)}
                    className={`w-full rounded-xl border p-3 text-left transition ${
                      active
                        ? "border-[var(--accent-primary)] bg-[var(--bg-elevated)]"
                        : "border-transparent hover:bg-[var(--bg-elevated)]/60"
                    }`}
                  >
                    <div className="flex items-start justify-between gap-2">
                      <span className="line-clamp-1 text-sm font-medium">{rec.title}</span>
                      {rec.pinned && (
                        <Pin className="mt-0.5 h-3.5 w-3.5 shrink-0 text-[var(--accent-primary)]" />
                      )}
                    </div>
                    <p className="mt-1 line-clamp-2 text-xs text-[var(--ink-secondary)]">
                      {rec.summary || rec.markdownResult.slice(0, 100)}
                    </p>
                    <div className="mt-2 flex items-center justify-between text-[11px] text-[var(--ink-muted)]">
                      <span>{TOOL_LABELS[rec.toolType] ?? rec.toolType}</span>
                      <span>{new Date(rec.updatedAt).toLocaleString("zh-CN", { month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit" })}</span>
                    </div>
                  </button>
                );
              })}
            </div>
          )}
        </div>
      </aside>

      {/* Right detail pane */}
      <section className="flex min-w-0 flex-1 flex-col bg-[var(--bg-canvas)]">
        {selected ? (
          <>
            <header className="flex items-center justify-between gap-3 border-b border-[var(--border-hairline)] bg-[var(--bg-surface)] px-6 py-4">
              <div className="min-w-0">
                <h2 className="truncate text-lg font-semibold">{selected.title}</h2>
                <p className="text-xs text-[var(--ink-muted)]">
                  更新于 {new Date(selected.updatedAt).toLocaleString("zh-CN")} · {selected.attachments.length} 个附件
                </p>
              </div>
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={() => handleTogglePin(selected)}
                  className="rounded-lg border border-[var(--border-hairline)] p-2 text-[var(--ink-secondary)] hover:text-[var(--accent-primary)]"
                  title="置顶/取消置顶"
                >
                  <Pin className="h-4 w-4" />
                </button>
                <button
                  type="button"
                  onClick={() => handleExportMarkdown(selected)}
                  className="rounded-lg border border-[var(--border-hairline)] p-2 text-[var(--ink-secondary)] hover:text-[var(--ink-primary)]"
                  title="导出 Markdown"
                >
                  <Download className="h-4 w-4" />
                </button>
                <button
                  type="button"
                  onClick={() => handleSoftDelete(selected)}
                  className="rounded-lg border border-[var(--border-hairline)] p-2 text-[var(--ink-secondary)] hover:text-[var(--status-danger)]"
                  title="移入回收站"
                >
                  <Trash2 className="h-4 w-4" />
                </button>
              </div>
            </header>

            <div className="flex-1 overflow-y-auto px-6 py-5">
              <div className="mx-auto max-w-3xl space-y-6">
                {selected.attachments.some((a) => a.localDataUrl) && (
                  <div className="flex flex-wrap gap-3">
                    {selected.attachments
                      .filter((a) => a.localDataUrl)
                      .map((att) => (
                        <img
                          key={att.id}
                          src={att.localDataUrl}
                          alt={att.fileName}
                          className="max-h-56 rounded-xl border border-[var(--border-hairline)] object-contain"
                        />
                      ))}
                  </div>
                )}

                <div className="rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-5">
                  <MarkdownView content={selected.markdownResult} />
                </div>

                {selected.turns.map((turn) => (
                  <div
                    key={turn.id}
                    className={`rounded-2xl border p-4 ${
                      turn.role === "user"
                        ? "ml-8 border-[var(--accent-primary)]/40 bg-[var(--bg-elevated)]"
                        : "mr-4 border-[var(--border-hairline)] bg-[var(--bg-surface)]"
                    }`}
                  >
                    <div className="mb-1 text-[11px] font-medium text-[var(--ink-muted)]">
                      {turn.role === "user" ? "你的追问" : `万事屋回复${turn.model ? ` · ${turn.model}` : ""}`}
                    </div>
                    <MarkdownView content={turn.content} />
                  </div>
                ))}

                {streamDraft && (
                  <div className="mr-4 rounded-2xl border border-[var(--accent-primary)]/40 bg-[var(--bg-surface)] p-4">
                    <div className="mb-1 text-[11px] font-medium text-[var(--accent-primary)]">
                      正在流式生成...
                    </div>
                    <MarkdownView content={streamDraft} />
                  </div>
                )}
              </div>
            </div>

            <footer className="border-t border-[var(--border-hairline)] bg-[var(--bg-surface)] p-4">
              {error && <p className="mb-2 text-xs text-[var(--status-danger)]">{error}</p>}
              <div className="mx-auto flex max-w-3xl gap-2">
                <input
                  value={followUp}
                  onChange={(e) => setFollowUp(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === "Enter" && !e.shiftKey) {
                      e.preventDefault();
                      void handleFollowUp();
                    }
                  }}
                  placeholder="继续追问这份记录的细节..."
                  className="flex-1 rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-4 py-2.5 text-sm outline-none focus:border-[var(--accent-primary)]"
                />
                <button
                  type="button"
                  disabled={sending || !followUp.trim()}
                  onClick={() => void handleFollowUp()}
                  className="inline-flex items-center gap-1.5 rounded-xl bg-[var(--accent-primary)] px-4 py-2.5 text-sm font-medium text-[var(--accent-primary-ink)] disabled:opacity-50"
                >
                  <Send className="h-4 w-4" />
                  追问
                </button>
              </div>
            </footer>
          </>
        ) : (
          <div className="flex flex-1 items-center justify-center text-sm text-[var(--ink-muted)]">
            选择左侧记录查看详情
          </div>
        )}
      </section>
    </div>
  );
}
