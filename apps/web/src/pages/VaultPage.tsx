import {
  generateUuidV7,
  type VaultCardKind,
  type VaultField,
  type VaultItem,
} from "@yorozuya/core";
import { useLiveQuery } from "dexie-react-hooks";
import { Copy, Eye, EyeOff, Lock, Plus, ShieldCheck, Trash2, Unlock } from "lucide-react";
import { useState } from "react";
import { webDb } from "../lib/db";

const KIND_LABELS: Record<VaultCardKind, string> = {
  address_card: "日本地址夹",
  residence_card: "在留卡",
  health_insurance: "国民健康保险证",
  my_number: "My Number 卡",
  passport: "护照",
  bank_card: "银行账户",
  important_doc: "重要文件 / 合同",
};

export function VaultPage() {
  const items = useLiveQuery(
    () =>
      webDb.vaultItems
        .filter((v) => !v.deletedAt)
        .reverse()
        .sortBy("updatedAt"),
    [],
    [],
  );

  const [locked, setLocked] = useState(false);
  const [revealedIds, setRevealedIds] = useState<Record<string, boolean>>({});
  const [creating, setCreating] = useState(false);
  const [kind, setKind] = useState<VaultCardKind>("address_card");
  const [title, setTitle] = useState("");
  const [subtitle, setSubtitle] = useState("");
  const [fieldsText, setFieldsText] = useState("郵便番号: 150-0001\n住所: 東京都渋谷区神宮前1-1-1\nフリガナ: ヤマダ ハナコ");
  const [notes, setNotes] = useState("");
  const [copiedMsg, setCopiedMsg] = useState<string | null>(null);

  const handleCopy = async (value: string, label: string) => {
    await navigator.clipboard.writeText(value);
    setCopiedMsg(`已复制「${label}」`);
    setTimeout(() => setCopiedMsg(null), 1800);
  };

  const handleCreate = async () => {
    if (!title.trim()) return;
    const fields: VaultField[] = fieldsText
      .split("\n")
      .map((line) => line.trim())
      .filter(Boolean)
      .map((line, idx) => {
        const sep = line.indexOf(":") >= 0 ? ":" : line.indexOf("：") >= 0 ? "：" : "";
        if (!sep) {
          return { key: `f_${idx}`, label: `字段 ${idx + 1}`, value: line, sensitive: kind !== "address_card" };
        }
        const i = line.indexOf(sep);
        const label = line.slice(0, i).trim();
        const value = line.slice(i + 1).trim();
        const sensitive =
          kind !== "address_card" ||
          /番号|号码|号|phone|tel|卡号|口座/i.test(label);
        return { key: `f_${idx}`, label, value, sensitive };
      });

    const now = new Date().toISOString();
    const newItem: VaultItem = {
      id: generateUuidV7(),
      kind,
      title: title.trim(),
      subtitle: subtitle.trim() || KIND_LABELS[kind],
      fields,
      attachments: [],
      notes: notes.trim(),
      createdAt: now,
      updatedAt: now,
      deletedAt: null,
    };

    await webDb.vaultItems.add(newItem);
    setTitle("");
    setSubtitle("");
    setNotes("");
    setCreating(false);
  };

  const handleDelete = async (id: string) => {
    const now = new Date().toISOString();
    await webDb.vaultItems.update(id, { deletedAt: now, updatedAt: now });
  };

  return (
    <div className="flex h-full min-h-0 flex-col bg-[var(--bg-canvas)]">
      <header className="flex flex-wrap items-center justify-between gap-3 border-b border-[var(--border-hairline)] bg-[var(--bg-surface)] px-6 py-4">
        <div>
          <h1 className="flex items-center gap-2 text-lg font-semibold">
            <ShieldCheck className="h-5 w-5 text-[var(--accent-primary)]" />
            证件夹与地址夹（E2EE Vault）
          </h1>
          <p className="text-xs text-[var(--ink-secondary)]">
            使用独立 <code>vault</code> 子密钥端到端加密同步，服务端永不接触明文。
          </p>
        </div>
        <div className="flex items-center gap-2">
          {copiedMsg && (
            <span className="rounded-lg bg-[var(--status-ok)]/15 px-3 py-1.5 text-xs text-[var(--status-ok)]">
              {copiedMsg}
            </span>
          )}
          <button
            type="button"
            onClick={() => setLocked((v) => !v)}
            className="inline-flex items-center gap-1.5 rounded-xl border border-[var(--border-hairline)] px-3 py-2 text-xs font-medium hover:border-[var(--accent-primary)]"
          >
            {locked ? <Unlock className="h-4 w-4" /> : <Lock className="h-4 w-4" />}
            {locked ? "解锁查看" : "防窥锁定"}
          </button>
          <button
            type="button"
            onClick={() => setCreating((v) => !v)}
            className="inline-flex items-center gap-1.5 rounded-xl bg-[var(--accent-primary)] px-3.5 py-2 text-xs font-semibold text-[var(--accent-primary-ink)]"
          >
            <Plus className="h-4 w-4" />
            新建卡片
          </button>
        </div>
      </header>

      <div className="flex-1 overflow-y-auto p-6">
        <div className="mx-auto max-w-5xl space-y-6">
          {creating && (
            <div className="rounded-2xl border border-[var(--accent-primary)]/40 bg-[var(--bg-surface)] p-5">
              <h2 className="mb-3 text-sm font-semibold">新增证件 / 地址 / 重要文件卡片</h2>
              <div className="grid gap-3 sm:grid-cols-2">
                <select
                  value={kind}
                  onChange={(e) => setKind(e.target.value as VaultCardKind)}
                  className="rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-3 py-2 text-sm"
                >
                  {Object.entries(KIND_LABELS).map(([k, label]) => (
                    <option key={k} value={k}>
                      {label}
                    </option>
                  ))}
                </select>
                <input
                  value={title}
                  onChange={(e) => setTitle(e.target.value)}
                  placeholder="标题（如：自宅住所 / 在留卡 / 租房重要合同）"
                  className="rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-3 py-2 text-sm"
                />
              </div>
              <textarea
                value={fieldsText}
                onChange={(e) => setFieldsText(e.target.value)}
                rows={4}
                placeholder="每行一个字段，格式：标签: 内容"
                className="mt-3 w-full rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] p-3 font-mono text-xs"
              />
              <input
                value={notes}
                onChange={(e) => setNotes(e.target.value)}
                placeholder="备注（如有效期提醒、办理网点）"
                className="mt-3 w-full rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-3 py-2 text-sm"
              />
              <div className="mt-4 flex justify-end gap-2">
                <button
                  type="button"
                  onClick={() => setCreating(false)}
                  className="rounded-xl border border-[var(--border-hairline)] px-4 py-2 text-xs"
                >
                  取消
                </button>
                <button
                  type="button"
                  onClick={() => void handleCreate()}
                  className="rounded-xl bg-[var(--accent-primary)] px-4 py-2 text-xs font-semibold text-[var(--accent-primary-ink)]"
                >
                  保存并加入 E2EE 同步
                </button>
              </div>
            </div>
          )}

          {locked ? (
            <div className="flex flex-col items-center justify-center rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] py-20 text-center">
              <Lock className="mb-3 h-10 w-10 text-[var(--accent-primary)]" />
              <p className="text-sm font-medium">证件夹与地址夹已防窥锁定</p>
              <p className="mt-1 text-xs text-[var(--ink-muted)]">点击右上角「解锁查看」恢复显示敏感字段</p>
            </div>
          ) : (
            <div className="grid gap-4 md:grid-cols-2">
              {items.map((item) => {
                const revealed = Boolean(revealedIds[item.id]);
                return (
                  <article
                    key={item.id}
                    className="flex flex-col rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-5"
                  >
                    <div className="flex items-start justify-between gap-2">
                      <div>
                        <span className="inline-block rounded-md bg-[var(--bg-subtle)] px-2 py-0.5 text-[11px] text-[var(--accent-primary)]">
                          {KIND_LABELS[item.kind]}
                        </span>
                        <h3 className="mt-1.5 text-base font-semibold">{item.title}</h3>
                        <p className="text-xs text-[var(--ink-muted)]">{item.subtitle}</p>
                      </div>
                      <div className="flex items-center gap-1">
                        <button
                          type="button"
                          onClick={() =>
                            setRevealedIds((prev) => ({ ...prev, [item.id]: !prev[item.id] }))
                          }
                          className="rounded-lg p-1.5 text-[var(--ink-secondary)] hover:bg-[var(--bg-elevated)]"
                          title={revealed ? "隐藏敏感字段" : "显示敏感字段"}
                        >
                          {revealed ? <EyeOff className="h-4 w-4" /> : <Eye className="h-4 w-4" />}
                        </button>
                        <button
                          type="button"
                          onClick={() => void handleDelete(item.id)}
                          className="rounded-lg p-1.5 text-[var(--ink-secondary)] hover:text-[var(--status-danger)]"
                          title="删除"
                        >
                          <Trash2 className="h-4 w-4" />
                        </button>
                      </div>
                    </div>

                    <div className="mt-4 space-y-2">
                      {item.fields.map((field) => {
                        const masked = field.sensitive && !revealed;
                        return (
                          <div
                            key={field.key}
                            className="flex items-center justify-between gap-2 rounded-xl bg-[var(--bg-canvas)] px-3 py-2"
                          >
                            <div className="min-w-0">
                              <div className="text-[11px] text-[var(--ink-muted)]">{field.label}</div>
                              <div className="truncate font-mono text-sm">
                                {masked ? "••••••••••••" : field.value}
                              </div>
                            </div>
                            <button
                              type="button"
                              onClick={() => void handleCopy(field.value, field.label)}
                              className="shrink-0 rounded-lg p-1.5 text-[var(--ink-secondary)] hover:text-[var(--accent-primary)]"
                              title="复制"
                            >
                              <Copy className="h-3.5 w-3.5" />
                            </button>
                          </div>
                        );
                      })}
                    </div>

                    {item.notes && (
                      <p className="mt-3 text-xs text-[var(--ink-secondary)]">{item.notes}</p>
                    )}
                  </article>
                );
              })}
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
