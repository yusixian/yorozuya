import {
  generateUuidV7,
  getBuiltinPresets,
  sha256Hex,
  streamAiCompletion,
  type MediaAttachment,
} from "@yorozuya/core";
import { useLiveQuery } from "dexie-react-hooks";
import { ImagePlus, Sparkles, X } from "lucide-react";
import { useCallback, useEffect, useMemo, useState } from "react";
import { MarkdownView } from "../components/MarkdownView";
import { getPortalSession, webDb } from "../lib/db";

interface PendingImage {
  id: string;
  fileName: string;
  mimeType: string;
  base64Data: string;
  dataUrl: string;
  sizeBytes: number;
  sha256: string;
}

async function fileToPendingImage(file: File): Promise<PendingImage> {
  const buf = new Uint8Array(await file.arrayBuffer());
  const sha256 = await sha256Hex(buf);
  const dataUrl = await new Promise<string>((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(String(reader.result));
    reader.onerror = () => reject(reader.error);
    reader.readAsDataURL(file);
  });
  const base64Data = dataUrl.split(",")[1] ?? "";
  return {
    id: generateUuidV7(),
    fileName: file.name || `paste-${Date.now()}.png`,
    mimeType: file.type || "image/png",
    base64Data,
    dataUrl,
    sizeBytes: file.size,
    sha256,
  };
}

export function VisionPage() {
  const presets = useMemo(() => getBuiltinPresets("vision"), []);
  const providers = useLiveQuery(() => webDb.providers.toArray(), [], []);

  const [selectedPresetId, setSelectedPresetId] = useState(presets[0]?.id ?? "freeform-ask");
  const [images, setImages] = useState<PendingImage[]>([]);
  const [userNote, setUserNote] = useState("");
  const [streaming, setStreaming] = useState(false);
  const [output, setOutput] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [savedNotice, setSavedNotice] = useState<string | null>(null);

  const selectedPreset = presets.find((p) => p.id === selectedPresetId) ?? presets[0];

  const appendFiles = useCallback(async (files: FileList | File[]) => {
    const list = Array.from(files).filter((f) => f.type.startsWith("image/"));
    if (list.length === 0) return;
    const loaded = await Promise.all(list.map(fileToPendingImage));
    setImages((prev) => [...prev, ...loaded]);
  }, []);

  // Global Cmd+V / Ctrl+V screenshot paste support
  useEffect(() => {
    const onPaste = (e: ClipboardEvent) => {
      const files: File[] = [];
      for (const item of Array.from(e.clipboardData?.items ?? [])) {
        if (item.type.startsWith("image/")) {
          const f = item.getAsFile();
          if (f) files.push(f);
        }
      }
      if (files.length > 0) {
        void appendFiles(files);
      }
    };
    window.addEventListener("paste", onPaste);
    return () => window.removeEventListener("paste", onPaste);
  }, [appendFiles]);

  const handleAnalyze = async () => {
    if (images.length === 0 || streaming) return;
    const provider = providers.find((p) => p.isDefault) ?? providers[0];
    if (!provider) {
      setError("请先前往「设置」添加 AI 供应商（支持 Gemini 原生 / OpenAI 兼容 / Portal 托管代理）。");
      return;
    }

    setError(null);
    setSavedNotice(null);
    setStreaming(true);
    setOutput("");

    try {
      const session = await getPortalSession();
      const promptText = selectedPreset.userPromptTemplate.replace(
        "{{userNote}}",
        userNote.trim() ? `\n补充说明：${userNote.trim()}` : "",
      );

      const res = await streamAiCompletion({
        provider,
        systemPrompt: selectedPreset.systemPrompt,
        messages: [
          {
            role: "user",
            text: promptText,
            images: images.map((img) => ({
              mimeType: img.mimeType,
              base64Data: img.base64Data,
            })),
          },
        ],
        portalBaseUrl: session?.portalBaseUrl,
        portalBearerToken: session?.bearerToken,
        onDelta: (delta) => setOutput((prev) => prev + delta),
      });

      const now = new Date().toISOString();
      const attachments: MediaAttachment[] = images.map((img) => ({
        id: img.id,
        mimeType: img.mimeType,
        fileName: img.fileName,
        sizeBytes: img.sizeBytes,
        sha256: img.sha256,
        localDataUrl: img.dataUrl,
      }));

      await webDb.records.add({
        id: generateUuidV7(),
        toolType: "vision",
        title: `${selectedPreset.title} · ${new Date().toLocaleDateString("zh-CN")}`,
        summary: res.text.slice(0, 140),
        presetId: selectedPreset.id,
        markdownResult: res.text,
        turns: [],
        attachments,
        tags: [selectedPreset.category],
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
      });
      setSavedNotice("已自动保存到本地记录本（开启 E2EE 后自动同步到手机与 Mac）。");
    } catch (err) {
      setError(err instanceof Error ? err.message : "解读请求失败");
    } finally {
      setStreaming(false);
    }
  };

  return (
    <div className="flex h-full min-h-0 flex-col lg:flex-row">
      {/* Left: image dropzone & preset selector */}
      <section className="flex w-full flex-col border-b border-[var(--border-hairline)] bg-[var(--bg-surface)] p-5 lg:w-[44%] lg:border-r lg:border-b-0">
        <div className="mb-4">
          <h1 className="text-lg font-semibold">多图图文解读（Vision）</h1>
          <p className="mt-0.5 text-xs text-[var(--ink-secondary)]">
            支持拖拽多图、点击选择，或直接按 <kbd className="rounded bg-[var(--bg-subtle)] px-1.5 py-0.5">⌘V</kbd> 粘贴日文截图。
          </p>
        </div>

        <label
          onDragOver={(e) => e.preventDefault()}
          onDrop={(e) => {
            e.preventDefault();
            void appendFiles(e.dataTransfer.files);
          }}
          className="flex cursor-pointer flex-col items-center justify-center rounded-2xl border-2 border-dashed border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-4 py-8 text-center transition hover:border-[var(--accent-primary)]"
        >
          <ImagePlus className="mb-2 h-8 w-8 text-[var(--accent-primary)]" />
          <span className="text-sm font-medium">拖入图片 / 点击上传 / ⌘V 粘贴截图</span>
          <span className="mt-1 text-xs text-[var(--ink-muted)]">支持役所公文、处方药袋、租房合同、餐厅菜单、邮件截图</span>
          <input
            type="file"
            accept="image/*"
            multiple
            className="hidden"
            onChange={(e) => {
              if (e.target.files) void appendFiles(e.target.files);
            }}
          />
        </label>

        {images.length > 0 && (
          <div className="mt-4 flex flex-wrap gap-2.5 overflow-y-auto max-h-48">
            {images.map((img) => (
              <div key={img.id} className="group relative">
                <img
                  src={img.dataUrl}
                  alt={img.fileName}
                  className="h-24 w-24 rounded-xl border border-[var(--border-hairline)] object-cover"
                />
                <button
                  type="button"
                  onClick={() => setImages((prev) => prev.filter((x) => x.id !== img.id))}
                  className="absolute -top-1.5 -right-1.5 rounded-full bg-[var(--bg-surface)] p-1 text-[var(--ink-primary)] shadow"
                >
                  <X className="h-3.5 w-3.5" />
                </button>
              </div>
            ))}
          </div>
        )}

        <div className="mt-5">
          <div className="mb-2 text-xs font-medium text-[var(--ink-secondary)]">场景预设（SSOT）</div>
          <div className="grid grid-cols-2 gap-2">
            {presets.map((preset) => (
              <button
                key={preset.id}
                type="button"
                onClick={() => setSelectedPresetId(preset.id)}
                className={`rounded-xl border p-2.5 text-left transition ${
                  preset.id === selectedPresetId
                    ? "border-[var(--accent-primary)] bg-[var(--bg-elevated)]"
                    : "border-[var(--border-hairline)] hover:border-[var(--ink-muted)]"
                }`}
              >
                <div className="text-xs font-semibold">{preset.title}</div>
                <div className="mt-0.5 line-clamp-1 text-[11px] text-[var(--ink-muted)]">
                  {preset.subtitle}
                </div>
              </button>
            ))}
          </div>
        </div>

        <textarea
          value={userNote}
          onChange={(e) => setUserNote(e.target.value)}
          rows={3}
          placeholder="可选：补充你的具体问题（例如“这份水费账单什么时候到期？能在便利店付吗？”）"
          className="mt-4 w-full rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] p-3 text-sm outline-none focus:border-[var(--accent-primary)]"
        />

        {error && <p className="mt-2 text-xs text-[var(--status-danger)]">{error}</p>}

        <button
          type="button"
          disabled={images.length === 0 || streaming}
          onClick={() => void handleAnalyze()}
          className="mt-4 inline-flex w-full items-center justify-center gap-2 rounded-xl bg-[var(--accent-primary)] px-4 py-3 text-sm font-semibold text-[var(--accent-primary-ink)] disabled:opacity-50"
        >
          <Sparkles className="h-4 w-4" />
          {streaming ? "正在流式解读..." : `开始解读（${images.length} 张图）`}
        </button>
      </section>

      {/* Right: streaming Markdown output */}
      <section className="flex min-w-0 flex-1 flex-col overflow-y-auto bg-[var(--bg-canvas)] p-6">
        <div className="mx-auto w-full max-w-3xl">
          {savedNotice && (
            <div className="mb-4 rounded-xl border border-[var(--status-ok)]/40 bg-[var(--status-ok)]/10 px-4 py-2.5 text-xs text-[var(--status-ok)]">
              {savedNotice}
            </div>
          )}
          {output ? (
            <div className="rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-6">
              <MarkdownView content={output} />
            </div>
          ) : (
            <div className="flex flex-col items-center justify-center rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)]/50 px-6 py-20 text-center text-sm text-[var(--ink-muted)]">
              <Sparkles className="mb-2 h-8 w-8 opacity-40" />
              <p>右侧将实时流式输出「核心结论与行动项」及完整日语对照解读</p>
            </div>
          )}
        </div>
      </section>
    </div>
  );
}
