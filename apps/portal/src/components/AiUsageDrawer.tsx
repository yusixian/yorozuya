"use client";

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { X } from "lucide-react";

const USD_TO_JPY_REF = 152;

const SCENE_LABELS: Record<string, string> = {
  vision: "拍照解读",
  audio: "录音纪要",
  lens: "屏幕翻译",
  pocket_fill: "工具填表",
  follow_up: "追问对话",
  other: "其他",
};

const HEATMAP_COLORS: Record<0 | 1 | 2 | 3 | 4, string> = {
  0: "bg-[#171512]",
  1: "bg-[#233329]",
  2: "bg-[#365945]",
  3: "bg-[#5A8C6F]",
  4: "bg-[#88B397]",
};

export function fmtTokens(tokens: number): string {
  if (!tokens || tokens <= 0) return "0";
  if (tokens >= 1_000_000) return `${(tokens / 1_000_000).toFixed(2)}M`;
  if (tokens >= 1_000) return `${(tokens / 1_000).toFixed(tokens >= 100_000 ? 0 : 1)}K`;
  return String(tokens);
}

export function fmtEstimatedJpy(microUsd: number): string {
  if (!microUsd || microUsd <= 0) return "¥0";
  const jpy = (microUsd / 1_000_000) * USD_TO_JPY_REF;
  if (jpy < 0.1) return "¥0.1";
  if (jpy < 10) return `¥${jpy.toFixed(2)}`;
  if (jpy < 100) return `¥${jpy.toFixed(1)}`;
  return `¥${Math.round(jpy)}`;
}

export function fmtEstimatedUsd(microUsd: number): string {
  if (!microUsd || microUsd <= 0) return "$0.00";
  const usd = microUsd / 1_000_000;
  return `$${usd.toFixed(usd >= 10 ? 1 : 2)}`;
}

export function fmtRelativeTime(iso: string | null): string {
  if (!iso) return "暂无";
  const ts = new Date(iso).getTime();
  if (Number.isNaN(ts)) return "暂无";
  const diffMin = Math.max(0, Math.floor((Date.now() - ts) / 60_000));
  if (diffMin < 1) return "刚刚";
  if (diffMin < 60) return `${diffMin} 分钟前`;
  const diffHour = Math.floor(diffMin / 60);
  if (diffHour < 24) return `${diffHour} 小时前`;
  const diffDay = Math.floor(diffHour / 24);
  if (diffDay === 1) return "昨天";
  return `${diffDay} 天前`;
}

interface CalendarDay {
  date: string;
  totalTokens: number;
  requestCount: number;
  estimatedCostMicroUsd: number;
  level: 0 | 1 | 2 | 3 | 4;
}

interface UsageDetailPayload {
  user: { id: string; name: string; email: string };
  kpiDays: number;
  summary: {
    totalTokens: number;
    inputTokens: number;
    outputTokens: number;
    requestCount: number;
    successCount: number;
    successRatePercent: number;
    estimatedCostMicroUsd: number;
  };
  calendar: CalendarDay[];
  byProfile: Array<{
    profileId: string | null;
    profileName: string;
    model: string;
    totalTokens: number;
    requestCount: number;
    estimatedCostMicroUsd: number;
    sharePercent: number;
  }>;
  selectedDate: string | null;
  recentLogs: Array<{
    id: string;
    profileName: string;
    model: string;
    operation: string;
    scene: string;
    success: boolean;
    httpStatus: number | null;
    latencyMs: number;
    inputTokens: number;
    outputTokens: number;
    estimatedCostMicroUsd: number;
    occurredAt: string;
  }>;
}

export function AiUsageDrawer({
  user,
  assignedCount,
  days,
  onClose,
}: {
  user: { id: string; name: string; email: string };
  assignedCount: number;
  days: 7 | 30 | 90;
  onClose: () => void;
}) {
  const [data, setData] = useState<UsageDetailPayload | null>(null);
  const [loading, setLoading] = useState(true);
  const [selectedDate, setSelectedDate] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const abortRef = useRef<AbortController | null>(null);
  const reqSeqRef = useRef(0);

  const loadDetail = useCallback(
    async (dateFilter: string | null) => {
      abortRef.current?.abort();
      const controller = new AbortController();
      abortRef.current = controller;
      const seq = ++reqSeqRef.current;

      setLoading(true);
      setError(null);
      try {
        const qs = new URLSearchParams({
          days: String(days),
          tzOffsetMin: String(new Date().getTimezoneOffset()),
        });
        if (dateFilter) qs.set("date", dateFilter);
        const res = await fetch(`/api/admin/users/${encodeURIComponent(user.id)}/ai-usage?${qs}`, {
          signal: controller.signal,
        });
        const json = await res.json();
        if (seq !== reqSeqRef.current) return;
        if (!res.ok) {
          throw new Error(json?.error || "加载失败");
        }
        setData(json);
      } catch (err) {
        if (err instanceof DOMException && err.name === "AbortError") return;
        if (seq !== reqSeqRef.current) return;
        setError(err instanceof Error ? err.message : "加载失败");
      } finally {
        if (seq === reqSeqRef.current) {
          setLoading(false);
        }
      }
    },
    [user.id, days],
  );

  useEffect(() => {
    setSelectedDate(null);
    loadDetail(null);
    return () => {
      abortRef.current?.abort();
    };
  }, [loadDetail]);

  const handleToggleDate = (date: string) => {
    const next = selectedDate === date ? null : date;
    setSelectedDate(next);
    loadDetail(next);
  };

  // 将日历按周列（每列 7 天，周一到周日对齐）分组
  const weeks = useMemo(() => {
    if (!data?.calendar?.length) return [] as Array<{ monthLabel: string; days: Array<CalendarDay | null> }>;
    const firstDate = new Date(`${data.calendar[0].date}T00:00:00Z`);
    const mondayOffset = (firstDate.getUTCDay() + 6) % 7;
    const padded: Array<CalendarDay | null> = [
      ...Array.from({ length: mondayOffset }, () => null),
      ...data.calendar,
    ];
    while (padded.length % 7 !== 0) {
      padded.push(null);
    }
    const cols: Array<{ monthLabel: string; days: Array<CalendarDay | null> }> = [];
    let lastMonth = -1;
    for (let i = 0; i < padded.length; i += 7) {
      const slice = padded.slice(i, i + 7);
      const firstReal = slice.find((d): d is CalendarDay => d !== null);
      let monthLabel = "";
      if (firstReal) {
        const m = Number(firstReal.date.slice(5, 7));
        if (m !== lastMonth) {
          monthLabel = `${m}月`;
          lastMonth = m;
        }
      }
      cols.push({ monthLabel, days: slice });
    }
    return cols;
  }, [data?.calendar]);

  const activeDay = useMemo(() => {
    if (!data?.calendar?.length) return null;
    if (selectedDate) {
      return data.calendar.find((d) => d.date === selectedDate) ?? null;
    }
    for (let i = data.calendar.length - 1; i >= 0; i--) {
      if (data.calendar[i].totalTokens > 0) return data.calendar[i];
    }
    return data.calendar[data.calendar.length - 1] ?? null;
  }, [data?.calendar, selectedDate]);

  return (
    <div className="fixed inset-0 z-40 flex justify-end bg-black/50 backdrop-blur-[1px]">
      <div className="absolute inset-0" onClick={onClose} />
      <aside className="relative z-10 flex h-full w-full max-w-[440px] flex-col gap-3.5 overflow-y-auto border-l border-[#D9A773]/35 bg-[#191613] p-5 text-[#F4EFE6] shadow-2xl">
        {/* 顶部用户信息 */}
        <div className="flex items-start justify-between gap-3">
          <div className="min-w-0">
            <div className="flex items-center gap-2">
              <h3 className="truncate text-base font-bold">{user.name}</h3>
              <span className="shrink-0 whitespace-nowrap rounded-md bg-[#27211B] px-2 py-0.5 text-[11px] text-[#D9A773]">
                {assignedCount} 配置
              </span>
            </div>
            <div className="mt-0.5 truncate text-xs text-[#70685E]">{user.email}</div>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="关闭"
            className="flex h-7 w-7 shrink-0 items-center justify-center rounded-lg border border-[#F4EFE6]/10 text-[#9C9387] hover:border-[#D9A773]/50 hover:text-[#F4EFE6]"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        {error && (
          <div className="rounded-xl border border-[#E05263]/35 bg-[#E05263]/10 px-3 py-2 text-xs text-[#E05263]">
            {error}
          </div>
        )}

        {/* 4 格 KPI */}
        <div className="grid grid-cols-4 gap-2">
          <div className="rounded-xl border border-[#D9A773]/35 bg-[#D9A773]/10 p-2.5">
            <div className="whitespace-nowrap text-[10px] text-[#9C9387]">{days}天估算</div>
            <div className="mt-1 whitespace-nowrap font-mono text-sm font-bold text-[#E2B47E]">
              {loading && !data ? "…" : fmtEstimatedJpy(data?.summary.estimatedCostMicroUsd ?? 0)}
            </div>
          </div>
          <div className="rounded-xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-2.5">
            <div className="whitespace-nowrap text-[10px] text-[#9C9387]">Token</div>
            <div className="mt-1 whitespace-nowrap font-mono text-sm font-bold">
              {loading && !data ? "…" : fmtTokens(data?.summary.totalTokens ?? 0)}
            </div>
          </div>
          <div className="rounded-xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-2.5">
            <div className="whitespace-nowrap text-[10px] text-[#9C9387]">请求</div>
            <div className="mt-1 whitespace-nowrap font-mono text-sm font-bold">
              {loading && !data ? "…" : (data?.summary.requestCount ?? 0)}
            </div>
          </div>
          <div className="rounded-xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-2.5">
            <div className="whitespace-nowrap text-[10px] text-[#9C9387]">成功率</div>
            <div className="mt-1 whitespace-nowrap font-mono text-sm font-bold text-[#88B397]">
              {loading && !data ? "…" : `${data?.summary.successRatePercent ?? 100}%`}
            </div>
          </div>
        </div>

        {/* 近 90 天热力日历（抹茶绿单色阶） */}
        <section className="rounded-xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-3.5">
          <div className="mb-2.5 flex items-center justify-between gap-2">
            <span className="text-xs font-bold">近 90 天</span>
            {activeDay && (
              <span className="whitespace-nowrap font-mono text-[11px] font-semibold text-[#E2B47E]">
                {activeDay.date.slice(5).replace("-", "/")} · {fmtTokens(activeDay.totalTokens)} ·{" "}
                {fmtEstimatedJpy(activeDay.estimatedCostMicroUsd)}
              </span>
            )}
          </div>

          <div className="flex items-start gap-1.5">
            {/* 7 行严格对齐的星期标签 */}
            <div className="flex shrink-0 flex-col gap-[3px]">
              <span className="h-3" />
              <span className="h-3.5 w-3 text-right text-[9px] leading-3.5 text-[#70685E]">一</span>
              <span className="h-3.5 w-3" />
              <span className="h-3.5 w-3 text-right text-[9px] leading-3.5 text-[#70685E]">三</span>
              <span className="h-3.5 w-3" />
              <span className="h-3.5 w-3 text-right text-[9px] leading-3.5 text-[#70685E]">五</span>
              <span className="h-3.5 w-3" />
              <span className="h-3.5 w-3 text-right text-[9px] leading-3.5 text-[#70685E]">日</span>
            </div>

            <div className="grid flex-1 gap-[3px]" style={{ gridTemplateColumns: `repeat(${Math.max(1, weeks.length)}, minmax(0, 1fr))` }}>
              {weeks.map((week, wIdx) => (
                <div key={wIdx} className="flex flex-col gap-[3px]">
                  <span className="h-3 whitespace-nowrap text-[9px] leading-3 text-[#70685E]">
                    {week.monthLabel}
                  </span>
                  {week.days.map((cell, dIdx) => {
                    if (!cell) {
                      return <span key={dIdx} className="h-3.5 rounded-[3px] opacity-0" />;
                    }
                    const isSelected = selectedDate === cell.date;
                    return (
                      <button
                        key={cell.date}
                        type="button"
                        onClick={() => handleToggleDate(cell.date)}
                        title={`${cell.date} · ${fmtTokens(cell.totalTokens)} tok · ${cell.requestCount} 次 · ${fmtEstimatedJpy(cell.estimatedCostMicroUsd)}`}
                        className={`h-3.5 rounded-[3px] transition ${HEATMAP_COLORS[cell.level]} ${
                          isSelected ? "ring-[1.5px] ring-inset ring-[#EFE9DE]" : "hover:brightness-125"
                        }`}
                      />
                    );
                  })}
                </div>
              ))}
            </div>
          </div>

          <div className="mt-2.5 flex items-center justify-end gap-1 text-[9.5px] text-[#70685E]">
            <span>少</span>
            <i className="inline-block h-2.5 w-2.5 rounded-[2px] bg-[#171512]" />
            <i className="inline-block h-2.5 w-2.5 rounded-[2px] bg-[#233329]" />
            <i className="inline-block h-2.5 w-2.5 rounded-[2px] bg-[#365945]" />
            <i className="inline-block h-2.5 w-2.5 rounded-[2px] bg-[#5A8C6F]" />
            <i className="inline-block h-2.5 w-2.5 rounded-[2px] bg-[#88B397]" />
            <span>多</span>
          </div>
        </section>

        {/* 配置分布 */}
        <section className="rounded-xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-3.5">
          <div className="mb-2.5 flex items-center justify-between">
            <span className="text-xs font-bold">配置</span>
          </div>
          {!data?.byProfile?.length ? (
            <div className="text-xs text-[#70685E]">暂无记录</div>
          ) : (
            <div className="space-y-2.5">
              {data.byProfile.map((item, idx) => (
                <div key={`${item.profileId ?? item.profileName}-${item.model}-${idx}`}>
                  <div className="mb-1 flex items-center justify-between gap-2 text-[11px]">
                    <span className="min-w-0 truncate">
                      {item.profileName} · <span className="font-mono text-[#70685E]">{item.model}</span>
                    </span>
                    <span className="shrink-0 whitespace-nowrap font-mono text-[#F4EFE6]">
                      {fmtTokens(item.totalTokens)} · {fmtEstimatedJpy(item.estimatedCostMicroUsd)}
                    </span>
                  </div>
                  <div className="h-1.5 overflow-hidden rounded-full bg-[#12100E]">
                    <div
                      className={`h-full rounded-full ${idx === 0 ? "bg-[#D9A773]" : "bg-[#88B397]"}`}
                      style={{ width: `${Math.max(4, item.sharePercent)}%` }}
                    />
                  </div>
                </div>
              ))}
            </div>
          )}
        </section>

        {/* 当日 / 最近记录 */}
        <section className="flex flex-1 flex-col rounded-xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-3.5">
          <div className="mb-2.5 flex items-center justify-between">
            <span className="text-xs font-bold">
              {selectedDate ? `${selectedDate.slice(5).replace("-", "/")} 记录` : "最近记录"}
            </span>
            {selectedDate && (
              <button
                type="button"
                onClick={() => handleToggleDate(selectedDate)}
                className="text-[11px] text-[#9C9387] hover:text-[#F4EFE6]"
              >
                全部
              </button>
            )}
          </div>
          {!data?.recentLogs?.length ? (
            <div className="text-xs text-[#70685E]">暂无记录</div>
          ) : (
            <div className="space-y-1.5">
              {data.recentLogs.map((log) => {
                const total = log.inputTokens + log.outputTokens;
                const timeStr = new Date(log.occurredAt).toLocaleTimeString("zh-CN", {
                  hour: "2-digit",
                  minute: "2-digit",
                  hour12: false,
                });
                return (
                  <div
                    key={log.id}
                    className={`flex items-center justify-between gap-2 rounded-lg border px-2.5 py-2 text-[11px] ${
                      log.success
                        ? "border-[#F4EFE6]/5 bg-[#12100E]"
                        : "border-[#E05263]/35 bg-[#12100E]"
                    }`}
                  >
                    <div className="min-w-0">
                      <div className="truncate font-semibold text-[#F4EFE6]">
                        {SCENE_LABELS[log.scene] ?? log.scene}
                      </div>
                      <div className="mt-0.5 truncate font-mono text-[10px] text-[#70685E]">
                        {timeStr} · {log.model || log.profileName} · {(log.latencyMs / 1000).toFixed(1)}s
                        {!log.success && log.httpStatus ? ` · HTTP ${log.httpStatus}` : ""}
                      </div>
                    </div>
                    <div className="shrink-0 whitespace-nowrap text-right">
                      <div
                        className={`font-mono font-bold ${
                          log.success ? "text-[#E2B47E]" : "text-[#E05263]"
                        }`}
                      >
                        {log.success ? fmtTokens(total) : log.httpStatus ?? "失败"}
                      </div>
                      <div className="mt-0.5 font-mono text-[10px] text-[#9C9387]">
                        {log.success ? fmtEstimatedJpy(log.estimatedCostMicroUsd) : "0"}
                      </div>
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </section>
      </aside>
    </div>
  );
}
