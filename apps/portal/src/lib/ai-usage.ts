import { and, desc, eq, gte, lte } from "drizzle-orm";
import { sha256Hex } from "@/lib/crypto";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { aiUsageEvents, cloudAiProfiles, userAiAssignments } from "@/lib/db/schema";

/** 参考汇率（用于估算日元显示，与 Android 端保持一致）。 */
export const USD_TO_JPY_REF = 152;
/** 默认时区偏移（分钟，同 JS Date.getTimezoneOffset() 语义，-540 表示 UTC+9 Asia/Tokyo）。 */
export const DEFAULT_TZ_OFFSET_MIN = -540;
const MAX_EVENT_PAST_MS = 365 * 86_400_000;
const MAX_EVENT_FUTURE_MS = 5 * 60_000;
const MAX_AGGREGATION_ROWS = 50_000;

interface ModelRatePerMillionUsd {
  prefix: string;
  inputUsd: number;
  outputUsd: number;
}

/**
 * 内置主流模型每 1M Token 参考单价（USD），按前缀从最具体到最通用匹配。
 */
const MODEL_RATES: ModelRatePerMillionUsd[] = [
  { prefix: "gemini-2.5-pro", inputUsd: 1.25, outputUsd: 10.0 },
  { prefix: "gemini-2.5-flash-lite", inputUsd: 0.1, outputUsd: 0.4 },
  { prefix: "gemini-2.5-flash", inputUsd: 0.3, outputUsd: 2.5 },
  { prefix: "gemini-2.0-flash-lite", inputUsd: 0.075, outputUsd: 0.3 },
  { prefix: "gemini-2.0-flash", inputUsd: 0.1, outputUsd: 0.4 },
  { prefix: "gemini-1.5-pro", inputUsd: 1.25, outputUsd: 5.0 },
  { prefix: "gemini-1.5-flash", inputUsd: 0.075, outputUsd: 0.3 },
  { prefix: "gpt-4.1-nano", inputUsd: 0.1, outputUsd: 0.4 },
  { prefix: "gpt-4.1-mini", inputUsd: 0.4, outputUsd: 1.6 },
  { prefix: "gpt-4.1", inputUsd: 2.0, outputUsd: 8.0 },
  { prefix: "gpt-4o-mini", inputUsd: 0.15, outputUsd: 0.6 },
  { prefix: "gpt-4o", inputUsd: 2.5, outputUsd: 10.0 },
  { prefix: "gpt-5-mini", inputUsd: 0.25, outputUsd: 2.0 },
  { prefix: "gpt-5-nano", inputUsd: 0.05, outputUsd: 0.4 },
  { prefix: "gpt-5", inputUsd: 1.25, outputUsd: 10.0 },
  { prefix: "claude-3-5-haiku", inputUsd: 0.8, outputUsd: 4.0 },
  { prefix: "claude-3-5-sonnet", inputUsd: 3.0, outputUsd: 15.0 },
  { prefix: "claude-sonnet-4", inputUsd: 3.0, outputUsd: 15.0 },
  { prefix: "claude-opus-4", inputUsd: 15.0, outputUsd: 75.0 },
  { prefix: "deepseek-reasoner", inputUsd: 0.55, outputUsd: 2.19 },
  { prefix: "deepseek-chat", inputUsd: 0.27, outputUsd: 1.1 },
  { prefix: "qwen", inputUsd: 0.3, outputUsd: 1.2 },
];

const DEFAULT_RATE: ModelRatePerMillionUsd = {
  prefix: "default",
  inputUsd: 0.3,
  outputUsd: 1.5,
};

export function estimateAiCostMicroUsd(
  model: string | null | undefined,
  inputTokens: number,
  outputTokens: number,
): number {
  const safeIn = Math.max(0, Math.floor(inputTokens || 0));
  const safeOut = Math.max(0, Math.floor(outputTokens || 0));
  if (safeIn === 0 && safeOut === 0) return 0;

  const normalized = (model ?? "").trim().toLowerCase().replace(/^models\//, "");
  const rate =
    MODEL_RATES.find((item) => normalized.includes(item.prefix)) ?? DEFAULT_RATE;
  // 1M tokens -> rate USD => 1 token -> rate microUSD
  const microUsd = safeIn * rate.inputUsd + safeOut * rate.outputUsd;
  return Math.max(0, Math.round(microUsd));
}

export function normalizeTzOffsetMin(raw: unknown): number {
  const n = typeof raw === "number" ? raw : Number(raw);
  if (!Number.isFinite(n)) return DEFAULT_TZ_OFFSET_MIN;
  return Math.max(-840, Math.min(840, Math.round(n)));
}

/**
 * 按客户端时区偏移（同 Date.getTimezoneOffset()，UTC+9 为 -540）计算 YYYY-MM-DD。
 */
export function formatDateKey(date: Date, tzOffsetMin: number = 0): string {
  const shifted = new Date(date.getTime() - tzOffsetMin * 60_000);
  const y = shifted.getUTCFullYear();
  const m = String(shifted.getUTCMonth() + 1).padStart(2, "0");
  const d = String(shifted.getUTCDate()).padStart(2, "0");
  return `${y}-${m}-${d}`;
}

export function formatUtcDateKey(date: Date): string {
  return formatDateKey(date, 0);
}

export function buildDateKeys(
  days: number,
  now: Date = new Date(),
  tzOffsetMin: number = 0,
): string[] {
  const safeDays = Math.max(1, Math.min(365, Math.floor(days)));
  const shiftedNow = new Date(now.getTime() - tzOffsetMin * 60_000);
  const endDayUtc = Date.UTC(
    shiftedNow.getUTCFullYear(),
    shiftedNow.getUTCMonth(),
    shiftedNow.getUTCDate(),
  );
  const keys: string[] = [];
  for (let i = safeDays - 1; i >= 0; i--) {
    keys.push(formatDateKey(new Date(endDayUtc - i * 86_400_000), 0));
  }
  return keys;
}

export function getWindowStartUtc(
  days: number,
  now: Date = new Date(),
  tzOffsetMin: number = 0,
): Date {
  const safeDays = Math.max(1, Math.min(365, Math.floor(days)));
  const shiftedNow = new Date(now.getTime() - tzOffsetMin * 60_000);
  const startOfTodayShifted = Date.UTC(
    shiftedNow.getUTCFullYear(),
    shiftedNow.getUTCMonth(),
    shiftedNow.getUTCDate(),
  );
  return new Date(startOfTodayShifted - (safeDays - 1) * 86_400_000 + tzOffsetMin * 60_000);
}

export function clampOccurredAt(rawIso: string, now: Date = new Date()): Date {
  const parsed = new Date(rawIso);
  if (Number.isNaN(parsed.getTime())) return now;
  const minMs = now.getTime() - MAX_EVENT_PAST_MS;
  const maxMs = now.getTime() + MAX_EVENT_FUTURE_MS;
  const clamped = Math.max(minMs, Math.min(maxMs, parsed.getTime()));
  return new Date(clamped);
}

export function computeHeatmapLevel(tokens: number, maxTokens: number): 0 | 1 | 2 | 3 | 4 {
  if (tokens <= 0 || maxTokens <= 0) return 0;
  const ratio = tokens / maxTokens;
  if (ratio >= 0.75) return 4;
  if (ratio >= 0.45) return 3;
  if (ratio >= 0.2) return 2;
  return 1;
}

export interface IncomingAiUsageEvent {
  id: string;
  cloudProfileId?: string | null;
  profileName?: string;
  protocol?: string;
  model?: string | null;
  operation: string;
  scene?: string;
  success: boolean;
  httpStatus?: number | null;
  latencyMs: number;
  inputTokens?: number | null;
  outputTokens?: number | null;
  occurredAt: string;
}

export async function recordUserAiUsageEvents(
  userId: string,
  events: IncomingAiUsageEvent[],
): Promise<{ accepted: number }> {
  if (events.length === 0) return { accepted: 0 };
  await ensureDatabaseSchema();

  // 仅允许归因到该用户被分配的云端配置，防止越权污染其他配置统计
  const assignedRows = await db
    .select({
      profileId: userAiAssignments.profileId,
      profileName: cloudAiProfiles.name,
    })
    .from(userAiAssignments)
    .innerJoin(cloudAiProfiles, eq(userAiAssignments.profileId, cloudAiProfiles.id))
    .where(eq(userAiAssignments.userId, userId));

  const assignedNameMap = new Map(assignedRows.map((r) => [r.profileId, r.profileName]));
  const now = new Date();

  const rows = events.map((ev) => {
    const rawProfileId = ev.cloudProfileId?.trim() || null;
    const resolvedProfileId =
      rawProfileId && assignedNameMap.has(rawProfileId) ? rawProfileId : null;
    const inputTokens = Math.max(0, Math.min(50_000_000, Math.floor(ev.inputTokens ?? 0)));
    const outputTokens = Math.max(0, Math.min(50_000_000, Math.floor(ev.outputTokens ?? 0)));
    const model = (ev.model ?? "").trim().slice(0, 120);
    const occurredAt = clampOccurredAt(ev.occurredAt, now);
    // 用 (userId, clientEventId) 哈希作为主键，避免跨用户 ID 碰撞同时保持同用户幂等
    const scopedId = sha256Hex(`${userId}:${ev.id.trim().slice(0, 64)}`).slice(0, 48);

    return {
      id: scopedId,
      userId,
      cloudProfileId: resolvedProfileId,
      profileName: (
        (resolvedProfileId ? assignedNameMap.get(resolvedProfileId) : null) ||
        ev.profileName ||
        ""
      )
        .trim()
        .slice(0, 80),
      protocol: (ev.protocol || "openai_compatible").trim().slice(0, 40),
      model,
      operation: ev.operation.trim().slice(0, 40),
      scene: (ev.scene || "other").trim().slice(0, 40),
      success: Boolean(ev.success),
      httpStatus: ev.httpStatus ?? null,
      latencyMs: Math.max(0, Math.min(600_000, Math.floor(ev.latencyMs || 0))),
      inputTokens,
      outputTokens,
      estimatedCostMicroUsd: ev.success
        ? estimateAiCostMicroUsd(model, inputTokens, outputTokens)
        : 0,
      occurredAt,
    };
  });

  await db
    .insert(aiUsageEvents)
    .values(rows)
    .onConflictDoNothing({ target: aiUsageEvents.id });

  return { accepted: rows.length };
}

export interface UserAiUsageBrief {
  totalTokens: number;
  inputTokens: number;
  outputTokens: number;
  requestCount: number;
  successCount: number;
  estimatedCostMicroUsd: number;
  lastUsedAt: string | null;
  recentDailyTokens: number[];
}

export interface AdminAiUsageOverview {
  days: number;
  totalTokens: number;
  inputTokens: number;
  outputTokens: number;
  requestCount: number;
  successCount: number;
  activeUserCount: number;
  estimatedCostMicroUsd: number;
  topProfile: {
    profileId: string | null;
    profileName: string;
    sharePercent: number;
    successRatePercent: number;
  } | null;
  byUser: Map<string, UserAiUsageBrief>;
}

export async function getAdminAiUsageOverview(
  days: number,
  tzOffsetMin: number = DEFAULT_TZ_OFFSET_MIN,
): Promise<AdminAiUsageOverview> {
  await ensureDatabaseSchema();
  const safeDays = days === 7 || days === 90 ? days : 30;
  const safeTz = normalizeTzOffsetMin(tzOffsetMin);
  const now = new Date();
  const since = getWindowStartUtc(safeDays, now, safeTz);
  const upperBound = new Date(now.getTime() + MAX_EVENT_FUTURE_MS);
  const sparkKeys = buildDateKeys(5, now, safeTz);

  const events = await db
    .select({
      userId: aiUsageEvents.userId,
      cloudProfileId: aiUsageEvents.cloudProfileId,
      profileName: aiUsageEvents.profileName,
      success: aiUsageEvents.success,
      inputTokens: aiUsageEvents.inputTokens,
      outputTokens: aiUsageEvents.outputTokens,
      estimatedCostMicroUsd: aiUsageEvents.estimatedCostMicroUsd,
      occurredAt: aiUsageEvents.occurredAt,
    })
    .from(aiUsageEvents)
    .where(and(gte(aiUsageEvents.occurredAt, since), lte(aiUsageEvents.occurredAt, upperBound)))
    .orderBy(desc(aiUsageEvents.occurredAt))
    .limit(MAX_AGGREGATION_ROWS);

  let totalTokens = 0;
  let inputTokens = 0;
  let outputTokens = 0;
  let requestCount = 0;
  let successCount = 0;
  let estimatedCostMicroUsd = 0;

  const userAcc = new Map<
    string,
    {
      totalTokens: number;
      inputTokens: number;
      outputTokens: number;
      requestCount: number;
      successCount: number;
      estimatedCostMicroUsd: number;
      lastUsedMs: number;
      dailyMap: Map<string, number>;
    }
  >();

  const profileAcc = new Map<
    string,
    { profileId: string | null; profileName: string; tokens: number; reqs: number; ok: number }
  >();

  for (const ev of events) {
    const tok = ev.inputTokens + ev.outputTokens;
    totalTokens += tok;
    inputTokens += ev.inputTokens;
    outputTokens += ev.outputTokens;
    requestCount += 1;
    if (ev.success) successCount += 1;
    estimatedCostMicroUsd += ev.estimatedCostMicroUsd;

    const u = userAcc.get(ev.userId) ?? {
      totalTokens: 0,
      inputTokens: 0,
      outputTokens: 0,
      requestCount: 0,
      successCount: 0,
      estimatedCostMicroUsd: 0,
      lastUsedMs: 0,
      dailyMap: new Map<string, number>(),
    };
    u.totalTokens += tok;
    u.inputTokens += ev.inputTokens;
    u.outputTokens += ev.outputTokens;
    u.requestCount += 1;
    if (ev.success) u.successCount += 1;
    u.estimatedCostMicroUsd += ev.estimatedCostMicroUsd;
    const ts = ev.occurredAt.getTime();
    if (ts > u.lastUsedMs) u.lastUsedMs = ts;
    const dayKey = formatDateKey(ev.occurredAt, safeTz);
    u.dailyMap.set(dayKey, (u.dailyMap.get(dayKey) ?? 0) + tok);
    userAcc.set(ev.userId, u);

    const pKey = ev.cloudProfileId ?? (ev.profileName || "未命名配置");
    const p = profileAcc.get(pKey) ?? {
      profileId: ev.cloudProfileId,
      profileName: ev.profileName || "云端配置",
      tokens: 0,
      reqs: 0,
      ok: 0,
    };
    p.tokens += tok;
    p.reqs += 1;
    if (ev.success) p.ok += 1;
    profileAcc.set(pKey, p);
  }

  let topProfile: AdminAiUsageOverview["topProfile"] = null;
  let bestProfile: {
    profileId: string | null;
    profileName: string;
    tokens: number;
    reqs: number;
    ok: number;
  } | null = null;
  for (const item of profileAcc.values()) {
    if (!bestProfile || item.tokens > bestProfile.tokens || (item.tokens === bestProfile.tokens && item.reqs > bestProfile.reqs)) {
      bestProfile = item;
    }
  }
  if (bestProfile) {
    topProfile = {
      profileId: bestProfile.profileId,
      profileName: bestProfile.profileName,
      sharePercent:
        totalTokens > 0
          ? Math.round((bestProfile.tokens / totalTokens) * 100)
          : requestCount > 0
            ? Math.round((bestProfile.reqs / requestCount) * 100)
            : 0,
      successRatePercent:
        bestProfile.reqs > 0 ? Math.round((bestProfile.ok / bestProfile.reqs) * 1000) / 10 : 100,
    };
  }

  const byUser = new Map<string, UserAiUsageBrief>();
  for (const [uid, acc] of userAcc.entries()) {
    byUser.set(uid, {
      totalTokens: acc.totalTokens,
      inputTokens: acc.inputTokens,
      outputTokens: acc.outputTokens,
      requestCount: acc.requestCount,
      successCount: acc.successCount,
      estimatedCostMicroUsd: acc.estimatedCostMicroUsd,
      lastUsedAt: acc.lastUsedMs > 0 ? new Date(acc.lastUsedMs).toISOString() : null,
      recentDailyTokens: sparkKeys.map((k) => acc.dailyMap.get(k) ?? 0),
    });
  }

  return {
    days: safeDays,
    totalTokens,
    inputTokens,
    outputTokens,
    requestCount,
    successCount,
    activeUserCount: userAcc.size,
    estimatedCostMicroUsd,
    topProfile,
    byUser,
  };
}

export interface UserAiUsageDetailResponse {
  userId: string;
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
  calendar: Array<{
    date: string;
    totalTokens: number;
    requestCount: number;
    estimatedCostMicroUsd: number;
    level: 0 | 1 | 2 | 3 | 4;
  }>;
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

export async function getAdminUserAiUsageDetail(
  userId: string,
  options?: {
    kpiDays?: number;
    calendarDays?: number;
    selectedDate?: string | null;
    tzOffsetMin?: number;
  },
): Promise<UserAiUsageDetailResponse> {
  await ensureDatabaseSchema();
  const kpiDays = options?.kpiDays === 7 || options?.kpiDays === 90 ? options.kpiDays : 30;
  const calendarDays = Math.max(kpiDays, Math.min(180, options?.calendarDays ?? 91));
  const safeTz = normalizeTzOffsetMin(options?.tzOffsetMin);
  const now = new Date();
  const calSince = getWindowStartUtc(calendarDays, now, safeTz);
  const kpiSinceMs = getWindowStartUtc(kpiDays, now, safeTz).getTime();
  const upperBound = new Date(now.getTime() + MAX_EVENT_FUTURE_MS);

  const events = await db
    .select()
    .from(aiUsageEvents)
    .where(
      and(
        eq(aiUsageEvents.userId, userId),
        gte(aiUsageEvents.occurredAt, calSince),
        lte(aiUsageEvents.occurredAt, upperBound),
      ),
    )
    .orderBy(desc(aiUsageEvents.occurredAt))
    .limit(MAX_AGGREGATION_ROWS);

  let totalTokens = 0;
  let inputTokens = 0;
  let outputTokens = 0;
  let requestCount = 0;
  let successCount = 0;
  let estimatedCostMicroUsd = 0;

  const dayMap = new Map<string, { tokens: number; reqs: number; cost: number }>();
  const profileMap = new Map<
    string,
    { profileId: string | null; profileName: string; model: string; tokens: number; reqs: number; cost: number }
  >();

  for (const ev of events) {
    const tok = ev.inputTokens + ev.outputTokens;
    const dKey = formatDateKey(ev.occurredAt, safeTz);
    const dEntry = dayMap.get(dKey) ?? { tokens: 0, reqs: 0, cost: 0 };
    dEntry.tokens += tok;
    dEntry.reqs += 1;
    dEntry.cost += ev.estimatedCostMicroUsd;
    dayMap.set(dKey, dEntry);

    if (ev.occurredAt.getTime() >= kpiSinceMs) {
      totalTokens += tok;
      inputTokens += ev.inputTokens;
      outputTokens += ev.outputTokens;
      requestCount += 1;
      if (ev.success) successCount += 1;
      estimatedCostMicroUsd += ev.estimatedCostMicroUsd;

      const pKey = `${ev.cloudProfileId ?? ev.profileName}::${ev.model}`;
      const pEntry = profileMap.get(pKey) ?? {
        profileId: ev.cloudProfileId,
        profileName: ev.profileName || "云端配置",
        model: ev.model || "unknown",
        tokens: 0,
        reqs: 0,
        cost: 0,
      };
      pEntry.tokens += tok;
      pEntry.reqs += 1;
      pEntry.cost += ev.estimatedCostMicroUsd;
      profileMap.set(pKey, pEntry);
    }
  }

  const dateKeys = buildDateKeys(calendarDays, now, safeTz);
  let maxDayTokens = 0;
  for (const k of dateKeys) {
    const t = dayMap.get(k)?.tokens ?? 0;
    if (t > maxDayTokens) maxDayTokens = t;
  }

  const calendar = dateKeys.map((date) => {
    const d = dayMap.get(date);
    const t = d?.tokens ?? 0;
    return {
      date,
      totalTokens: t,
      requestCount: d?.reqs ?? 0,
      estimatedCostMicroUsd: d?.cost ?? 0,
      level: computeHeatmapLevel(t, maxDayTokens),
    };
  });

  const byProfile = Array.from(profileMap.values())
    .sort((a, b) => b.tokens - a.tokens || b.reqs - a.reqs)
    .slice(0, 6)
    .map((item) => ({
      profileId: item.profileId,
      profileName: item.profileName,
      model: item.model,
      totalTokens: item.tokens,
      requestCount: item.reqs,
      estimatedCostMicroUsd: item.cost,
      sharePercent:
        totalTokens > 0
          ? Math.round((item.tokens / totalTokens) * 100)
          : requestCount > 0
            ? Math.round((item.reqs / requestCount) * 100)
            : 0,
    }));

  const normalizedSelectedDate =
    options?.selectedDate && /^\d{4}-\d{2}-\d{2}$/.test(options.selectedDate)
      ? options.selectedDate
      : null;

  const filteredLogs = normalizedSelectedDate
    ? events.filter((ev) => formatDateKey(ev.occurredAt, safeTz) === normalizedSelectedDate)
    : events;

  return {
    userId,
    kpiDays,
    summary: {
      totalTokens,
      inputTokens,
      outputTokens,
      requestCount,
      successCount,
      successRatePercent:
        requestCount > 0 ? Math.round((successCount / requestCount) * 1000) / 10 : 100,
      estimatedCostMicroUsd,
    },
    calendar,
    byProfile,
    selectedDate: normalizedSelectedDate,
    recentLogs: filteredLogs.slice(0, 30).map((ev) => ({
      id: ev.id,
      profileName: ev.profileName || "云端配置",
      model: ev.model,
      operation: ev.operation,
      scene: ev.scene,
      success: ev.success,
      httpStatus: ev.httpStatus,
      latencyMs: ev.latencyMs,
      inputTokens: ev.inputTokens,
      outputTokens: ev.outputTokens,
      estimatedCostMicroUsd: ev.estimatedCostMicroUsd,
      occurredAt: ev.occurredAt.toISOString(),
    })),
  };
}
