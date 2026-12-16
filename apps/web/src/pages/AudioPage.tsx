import {
  generateUuidV7,
  getBuiltinPresets,
  streamAiCompletion,
  type AudioMark,
} from "@yorozuya/core";
import { useLiveQuery } from "dexie-react-hooks";
import { BookmarkPlus, FileAudio, Mic, Square } from "lucide-react";
import { useMemo, useRef, useState } from "react";
import { MarkdownView } from "../components/MarkdownView";
import { getPortalSession, webDb } from "../lib/db";

export function AudioPage() {
  const presets = useMemo(() => getBuiltinPresets("audio"), []);
  const providers = useLiveQuery(() => webDb.providers.toArray(), [], []);

  const audioRef = useRef<HTMLAudioElement | null>(null);
  const recorderRef = useRef<MediaRecorder | null>(null);
  const chunksRef = useRef<Blob[]>([]);

  const [audioUrl, setAudioUrl] = useState<string | null>(null);
  const [fileName, setFileName] = useState("");
  const [recording, setRecording] = useState(false);
  const [speed, setSpeed] = useState(1);
  const [marks, setMarks] = useState<AudioMark[]>([]);
  const [transcriptNote, setTranscriptNote] = useState("");
  const [presetId, setPresetId] = useState(presets[0]?.id ?? "freeform-ask");
  const [output, setOutput] = useState("");
  const [analyzing, setAnalyzing] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleImportFile = (file: File) => {
    if (audioUrl) URL.revokeObjectURL(audioUrl);
    setAudioUrl(URL.createObjectURL(file));
    setFileName(file.name);
    setMarks([]);
  };

  const handleToggleRecord = async () => {
    if (recording) {
      recorderRef.current?.stop();
      setRecording(false);
      return;
    }
    try {
      const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
      const mr = new MediaRecorder(stream);
      chunksRef.current = [];
      mr.ondataavailable = (ev) => {
        if (ev.data.size > 0) chunksRef.current.push(ev.data);
      };
      mr.onstop = () => {
        const blob = new Blob(chunksRef.current, { type: mr.mimeType || "audio/webm" });
        if (audioUrl) URL.revokeObjectURL(audioUrl);
        setAudioUrl(URL.createObjectURL(blob));
        setFileName(`web-recording-${new Date().toISOString().slice(11, 19)}.webm`);
        stream.getTracks().forEach((t) => t.stop());
      };
      mr.start();
      recorderRef.current = mr;
      setRecording(true);
    } catch {
      setError("无法获取麦克风权限，请直接导入手机录音文件进行回放与整理。");
    }
  };

  const handleAddMark = () => {
    const ms = Math.round((audioRef.current?.currentTime ?? 0) * 1000);
    setMarks((prev) => [
      ...prev,
      {
        id: generateUuidV7(),
        offsetMs: ms,
        label: `重点 #${prev.length + 1}`,
        createdAt: new Date().toISOString(),
      },
    ]);
  };

  const handleSpeedChange = (next: number) => {
    setSpeed(next);
    if (audioRef.current) audioRef.current.playbackRate = next;
  };

  const handleSummarize = async () => {
    if (!transcriptNote.trim() || analyzing) return;
    const provider = providers.find((p) => p.isDefault) ?? providers[0];
    if (!provider) {
      setError("请先在「设置」中配置 AI 供应商。");
      return;
    }
    const preset = presets.find((p) => p.id === presetId) ?? presets[0];
    setError(null);
    setAnalyzing(true);
    setOutput("");

    try {
      const session = await getPortalSession();
      const markText =
        marks.length > 0
          ? `\n重点时间点：\n${marks.map((m) => `- ${(m.offsetMs / 1000).toFixed(1)}s ${m.label}`).join("\n")}`
          : "";
      const res = await streamAiCompletion({
        provider,
        systemPrompt: preset.systemPrompt,
        messages: [
          {
            role: "user",
            text: `请整理以下录音转写/要点（文件：${fileName || "未命名录音"}）：\n${transcriptNote}${markText}`,
          },
        ],
        portalBaseUrl: session?.portalBaseUrl,
        portalBearerToken: session?.bearerToken,
        onDelta: (d) => setOutput((prev) => prev + d),
      });

      const now = new Date().toISOString();
      await webDb.records.add({
        id: generateUuidV7(),
        toolType: "audio",
        title: `录音整理 · ${fileName || new Date().toLocaleDateString("zh-CN")}`,
        summary: res.text.slice(0, 140),
        presetId: preset.id,
        sourceText: transcriptNote,
        markdownResult: res.text,
        turns: [],
        attachments: [],
        marks,
        tags: ["audio", preset.category],
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
      });
    } catch (err) {
      setError(err instanceof Error ? err.message : "整理失败");
    } finally {
      setAnalyzing(false);
    }
  };

  return (
    <div className="h-full overflow-y-auto bg-[var(--bg-canvas)] p-6">
      <div className="mx-auto max-w-4xl space-y-5">
        <header>
          <h1 className="text-lg font-semibold">录音回放与纪要整理（Audio）</h1>
          <p className="text-xs text-[var(--ink-secondary)]">
            导入手机端长录音切片或短录辅助，支持倍速回放、Mark 标重点跳转，以及结合场景预设生成结构化纪要。
          </p>
        </header>

        <section className="rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-5">
          <div className="flex flex-wrap items-center gap-3">
            <label className="inline-flex cursor-pointer items-center gap-2 rounded-xl border border-[var(--border-hairline)] px-4 py-2 text-xs font-medium hover:border-[var(--accent-primary)]">
              <FileAudio className="h-4 w-4 text-[var(--accent-primary)]" />
              导入音频文件
              <input
                type="file"
                accept="audio/*"
                className="hidden"
                onChange={(e) => {
                  const f = e.target.files?.[0];
                  if (f) handleImportFile(f);
                }}
              />
            </label>
            <button
              type="button"
              onClick={() => void handleToggleRecord()}
              className={`inline-flex items-center gap-2 rounded-xl px-4 py-2 text-xs font-semibold ${
                recording
                  ? "bg-[var(--status-danger)] text-white"
                  : "bg-[var(--accent-primary)] text-[var(--accent-primary-ink)]"
              }`}
            >
              {recording ? <Square className="h-3.5 w-3.5" /> : <Mic className="h-3.5 w-3.5" />}
              {recording ? "停止录音" : "浏览器短录"}
            </button>
            {fileName && <span className="text-xs text-[var(--ink-muted)]">{fileName}</span>}
          </div>

          {audioUrl && (
            <div className="mt-4 space-y-3">
              <audio ref={audioRef} src={audioUrl} controls className="w-full" />
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="flex items-center gap-1.5">
                  {[0.75, 1, 1.25, 1.5, 2].map((s) => (
                    <button
                      key={s}
                      type="button"
                      onClick={() => handleSpeedChange(s)}
                      className={`rounded-lg px-2.5 py-1 text-xs ${
                        speed === s
                          ? "bg-[var(--accent-primary)] text-[var(--accent-primary-ink)]"
                          : "bg-[var(--bg-elevated)]"
                      }`}
                    >
                      {s}x
                    </button>
                  ))}
                </div>
                <button
                  type="button"
                  onClick={handleAddMark}
                  className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--border-hairline)] px-3 py-1 text-xs hover:border-[var(--accent-primary)]"
                >
                  <BookmarkPlus className="h-3.5 w-3.5" />
                  Mark 当前时间点
                </button>
              </div>
              {marks.length > 0 && (
                <div className="flex flex-wrap gap-2">
                  {marks.map((m) => (
                    <button
                      key={m.id}
                      type="button"
                      onClick={() => {
                        if (audioRef.current) audioRef.current.currentTime = m.offsetMs / 1000;
                      }}
                      className="rounded-lg bg-[var(--bg-elevated)] px-2.5 py-1 font-mono text-xs text-[var(--accent-primary)]"
                    >
                      {(m.offsetMs / 1000).toFixed(1)}s · {m.label}
                    </button>
                  ))}
                </div>
              )}
            </div>
          )}
        </section>

        <section className="rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-5">
          <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
            <h2 className="text-sm font-semibold">转写文本 / 会议要点整理</h2>
            <select
              value={presetId}
              onChange={(e) => setPresetId(e.target.value)}
              className="rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-3 py-1.5 text-xs"
            >
              {presets.map((p) => (
                <option key={p.id} value={p.id}>
                  {p.title}
                </option>
              ))}
            </select>
          </div>
          <textarea
            value={transcriptNote}
            onChange={(e) => setTranscriptNote(e.target.value)}
            rows={5}
            placeholder="粘贴端侧同传字幕、诊所/中介对话摘录或录音要点，AI 将按场景预设提炼「核心结论与行动项」..."
            className="w-full rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] p-3 text-sm outline-none focus:border-[var(--accent-primary)]"
          />
          {error && <p className="mt-2 text-xs text-[var(--status-danger)]">{error}</p>}
          <button
            type="button"
            disabled={!transcriptNote.trim() || analyzing}
            onClick={() => void handleSummarize()}
            className="mt-3 rounded-xl bg-[var(--accent-primary)] px-5 py-2.5 text-xs font-semibold text-[var(--accent-primary-ink)] disabled:opacity-50"
          >
            {analyzing ? "正在整理..." : "生成结构化纪要并归档"}
          </button>
        </section>

        {output && (
          <section className="rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-6">
            <MarkdownView content={output} />
          </section>
        )}
      </div>
    </div>
  );
}
