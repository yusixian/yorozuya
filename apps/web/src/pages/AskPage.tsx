import { generateUuidV7, streamAiCompletion, type ChatTurn } from "@yorozuya/core";
import { useLiveQuery } from "dexie-react-hooks";
import { MessageSquarePlus, Send } from "lucide-react";
import { useState } from "react";
import { MarkdownView } from "../components/MarkdownView";
import { getPortalSession, webDb } from "../lib/db";

const ASK_SYSTEM_PROMPT =
  "你是 Yorozuya 万事屋的在日生活助手。用简洁、实用、条理清晰的简体中文回答用户在日生活、行政手续、交通、消费、语言与应急问题，必要时附带可直接使用的礼貌日语表达。";

export function AskPage() {
  const providers = useLiveQuery(() => webDb.providers.toArray(), [], []);
  const [recordId, setRecordId] = useState<string | null>(null);
  const [turns, setTurns] = useState<ChatTurn[]>([]);
  const [input, setInput] = useState("");
  const [streaming, setStreaming] = useState(false);
  const [draft, setDraft] = useState("");
  const [error, setError] = useState<string | null>(null);

  const handleNewChat = () => {
    setRecordId(null);
    setTurns([]);
    setDraft("");
    setError(null);
  };

  const handleSend = async () => {
    const q = input.trim();
    if (!q || streaming) return;
    const provider = providers.find((p) => p.isDefault) ?? providers[0];
    if (!provider) {
      setError("请先在「设置」中配置 AI 供应商。");
      return;
    }

    setError(null);
    setInput("");
    setStreaming(true);
    setDraft("");

    const now = new Date().toISOString();
    const userTurn: ChatTurn = { id: generateUuidV7(), role: "user", content: q, createdAt: now };
    const nextTurns = [...turns, userTurn];
    setTurns(nextTurns);

    try {
      const session = await getPortalSession();
      const res = await streamAiCompletion({
        provider,
        systemPrompt: ASK_SYSTEM_PROMPT,
        messages: nextTurns.map((t) => ({ role: t.role, text: t.content })),
        portalBaseUrl: session?.portalBaseUrl,
        portalBearerToken: session?.bearerToken,
        onDelta: (delta) => setDraft((prev) => prev + delta),
      });

      const doneAt = new Date().toISOString();
      const assistantTurn: ChatTurn = {
        id: generateUuidV7(),
        role: "assistant",
        content: res.text,
        createdAt: doneAt,
        model: res.model,
      };
      const finalTurns = [...nextTurns, assistantTurn];
      setTurns(finalTurns);

      const id = recordId ?? generateUuidV7();
      if (!recordId) {
        setRecordId(id);
        await webDb.records.add({
          id,
          toolType: "ask",
          title: q.slice(0, 48),
          summary: res.text.slice(0, 140),
          markdownResult: res.text,
          turns: finalTurns.slice(2),
          attachments: [],
          tags: ["ask"],
          createdAt: now,
          updatedAt: doneAt,
          deletedAt: null,
        });
      } else {
        await webDb.records.update(id, {
          turns: finalTurns.slice(2),
          updatedAt: doneAt,
        });
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : "发送失败");
    } finally {
      setStreaming(false);
      setDraft("");
    }
  };

  return (
    <div className="flex h-full min-h-0 flex-col bg-[var(--bg-canvas)]">
      <header className="flex items-center justify-between border-b border-[var(--border-hairline)] bg-[var(--bg-surface)] px-6 py-4">
        <div>
          <h1 className="text-lg font-semibold">万事问（Ask Yorozuya）</h1>
          <p className="text-xs text-[var(--ink-secondary)]">
            每次提问自动沉淀进本地记录本，并随 E2EE 端到端加密同步到手机与 Mac。
          </p>
        </div>
        <button
          type="button"
          onClick={handleNewChat}
          className="inline-flex items-center gap-1.5 rounded-xl border border-[var(--border-hairline)] px-3 py-2 text-xs font-medium hover:border-[var(--accent-primary)]"
        >
          <MessageSquarePlus className="h-4 w-4" />
          新对话
        </button>
      </header>

      <div className="flex-1 overflow-y-auto px-6 py-5">
        <div className="mx-auto max-w-3xl space-y-4">
          {turns.length === 0 && !draft && (
            <div className="grid gap-2.5 pt-8 sm:grid-cols-2">
              {[
                "去区役所办转入届需要带哪些材料？日语怎么跟窗口说？",
                "在日本搬家退租时，哪些清扫费用容易被坑？",
                "去医院看感冒，挂号和药局取药的常用日语对话",
                "垃圾分类里「粗大ごみ」怎么预约处理？",
              ].map((sample) => (
                <button
                  key={sample}
                  type="button"
                  onClick={() => setInput(sample)}
                  className="rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-4 text-left text-sm text-[var(--ink-secondary)] transition hover:border-[var(--accent-primary)] hover:text-[var(--ink-primary)]"
                >
                  {sample}
                </button>
              ))}
            </div>
          )}

          {turns.map((turn) => (
            <div
              key={turn.id}
              className={`rounded-2xl border p-4 ${
                turn.role === "user"
                  ? "ml-10 border-[var(--accent-primary)]/40 bg-[var(--bg-elevated)]"
                  : "mr-6 border-[var(--border-hairline)] bg-[var(--bg-surface)]"
              }`}
            >
              <div className="mb-1 text-[11px] font-medium text-[var(--ink-muted)]">
                {turn.role === "user" ? "你" : `万事屋${turn.model ? ` · ${turn.model}` : ""}`}
              </div>
              <MarkdownView content={turn.content} />
            </div>
          ))}

          {draft && (
            <div className="mr-6 rounded-2xl border border-[var(--accent-primary)]/40 bg-[var(--bg-surface)] p-4">
              <div className="mb-1 text-[11px] font-medium text-[var(--accent-primary)]">
                正在回复...
              </div>
              <MarkdownView content={draft} />
            </div>
          )}
        </div>
      </div>

      <footer className="border-t border-[var(--border-hairline)] bg-[var(--bg-surface)] p-4">
        {error && <p className="mx-auto mb-2 max-w-3xl text-xs text-[var(--status-danger)]">{error}</p>}
        <div className="mx-auto flex max-w-3xl gap-2">
          <input
            value={input}
            onChange={(e) => setInput(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === "Enter" && !e.shiftKey) {
                e.preventDefault();
                void handleSend();
              }
            }}
            placeholder="问点什么关于在日生活的事..."
            className="flex-1 rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-4 py-3 text-sm outline-none focus:border-[var(--accent-primary)]"
          />
          <button
            type="button"
            disabled={streaming || !input.trim()}
            onClick={() => void handleSend()}
            className="inline-flex items-center gap-1.5 rounded-xl bg-[var(--accent-primary)] px-5 py-3 text-sm font-semibold text-[var(--accent-primary-ink)] disabled:opacity-50"
          >
            <Send className="h-4 w-4" />
            发送
          </button>
        </div>
      </footer>
    </div>
  );
}
