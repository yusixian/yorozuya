"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import {
  Bug,
  Check,
  Copy,
  Database,
  HardDrive,
  KeyRound,
  LogOut,
  Package,
  Plus,
  QrCode,
  RefreshCw,
  Shield,
  Sparkles,
  Trash2,
  Upload,
  Users,
  Globe,
  X,
} from "lucide-react";

import {
  AiUsageDrawer,
  fmtEstimatedJpy,
  fmtEstimatedUsd,
  fmtRelativeTime,
  fmtTokens,
} from "@/components/AiUsageDrawer";

type AdminTab = "users" | "ai" | "storage" | "releases" | "bugs";

interface WebSearchProfileRow {
  id: string;
  name: string;
  providerType: "brave";
  resultCount: number;
  apiKeyHint: string;
  note: string;
  enabled: boolean;
  configVersion: number;
  updatedAt: string;
  assignedUserIds: string[];
}

interface UserAiUsageBrief {
  totalTokens: number;
  inputTokens: number;
  outputTokens: number;
  requestCount: number;
  successCount: number;
  estimatedCostMicroUsd: number;
  lastUsedAt: string | null;
  recentDailyTokens: number[];
}

interface AdminAiSummary {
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
}

interface UserRow {
  id: string;
  name: string;
  email: string;
  role: string;
  banned: boolean;
  createdAt: string;
  assignments: Array<{ profileId: string; isDefault: boolean }>;
  storageBytes: number;
  storageObjectCount: number;
  backupCount: number;
  screenshotCount: number;
  aiUsage?: UserAiUsageBrief;
}

interface InviteRow {
  id: string;
  code: string;
  label: string;
  maxUses: number;
  usedCount: number;
  active: boolean;
  expiresAt: string | null;
  createdAt: string;
}

interface AiProfileRow {
  id: string;
  name: string;
  protocol: "gemini_native" | "openai_compatible";
  baseUrl: string;
  defaultModel: string;
  audioMode: "native_inline" | "openai_input_audio" | "openai_stt_two_stage";
  sttModel: string | null;
  capabilities: { vision: boolean; audio: boolean; streaming: boolean; stt: boolean };
  apiKeyHint: string;
  note: string;
  enabled: boolean;
  configVersion: number;
  updatedAt: string;
}

interface StorageSettingsView {
  enabled: boolean;
  endpoint: string;
  region: string;
  bucket: string;
  accessKeyId: string;
  hasSecretKey: boolean;
  secretKeyHint: string;
  publicBaseUrl: string;
  forcePathStyle: boolean;
  perUserQuotaMb: number;
  apkRetentionCount: number;
  activeDriver: "s3" | "local";
  updatedAt: string | null;
}

interface StorageUsageSummary {
  totalBytes: number;
  totalObjects: number;
  apkBytes: number;
  apkCount: number;
  screenshotBytes: number;
  screenshotCount: number;
  backupBytes: number;
  backupCount: number;
  perUserQuotaMb: number;
  byUser: Array<{
    userId: string;
    userName: string;
    userEmail: string;
    totalBytes: number;
    objectCount: number;
    backupBytes: number;
    backupCount: number;
    screenshotBytes: number;
    screenshotCount: number;
  }>;
}

interface ReleaseRow {
  id: string;
  channel: string;
  versionName: string;
  versionCode: number;
  gitSha: string;
  title: string;
  changelog: string;
  fileName: string;
  sizeBytes: number;
  sha256: string;
  apkAvailable: boolean;
  storageProvider: string;
  forceUpdate: boolean;
  published: boolean;
  publishedAt: string;
  downloadPath: string;
}

interface GithubSyncSettingsView {
  enabled: boolean;
  repoSlug: string;
  hasToken: boolean;
  tokenHint: string;
  autoSyncIntervalMin: number;
  lastSyncedAt: string | null;
  lastSyncStatus: string;
  lastSyncMessage: string;
}

interface BugRow {
  id: string;
  userId: string | null;
  reporterName: string;
  category: string;
  description: string;
  status: "open" | "triaged" | "fixed" | "wontfix";
  appVersion: string;
  versionCode: number;
  gitSha: string;
  deviceInfo: string;
  currentRoute: string;
  crashReport: string;
  recentRequestLogs: Array<{
    operation: string;
    protocol: string;
    model?: string | null;
    httpStatus?: number | null;
    success: boolean;
    latencyMs: number;
    summary: string;
    createdAt: string;
  }>;
  screenshotObjectIds: string[];
  adminNote: string;
  createdAt: string;
}

function fmtBytes(bytes: number): string {
  if (!bytes || bytes <= 0) return "0 B";
  const units = ["B", "KB", "MB", "GB"];
  let val = bytes;
  let i = 0;
  while (val >= 1024 && i < units.length - 1) {
    val /= 1024;
    i++;
  }
  return i === 0 ? `${Math.round(val)} B` : `${val.toFixed(val >= 10 ? 1 : 2)} ${units[i]}`;
}

const BUG_CATEGORY_LABELS: Record<string, string> = {
  crash: "闪退卡死",
  ai_error: "AI 报错",
  screen_lens: "屏幕翻译",
  audio_vision: "录音拍照",
  ui_issue: "界面显示",
  suggestion: "功能建议",
  other: "其他",
};

const BUG_STATUS_LABELS: Record<string, { label: string; cls: string }> = {
  open: { label: "待处理", cls: "bg-[#E05263]/15 text-[#E05263]" },
  triaged: { label: "排查中", cls: "bg-[#E6C25A]/15 text-[#E6C25A]" },
  fixed: { label: "已修复", cls: "bg-[#88B397]/15 text-[#88B397]" },
  wontfix: { label: "暂不处理", cls: "bg-[#9C9387]/15 text-[#9C9387]" },
};

export function AdminConsole({
  currentAdmin,
}: {
  currentAdmin: { id: string; name: string; email: string };
}) {
  const router = useRouter();
  const [tab, setTab] = useState<AdminTab>("users");
  const [toast, setToast] = useState<{ kind: "ok" | "err"; text: string } | null>(null);
  const [loading, setLoading] = useState(false);

  const [users, setUsers] = useState<UserRow[]>([]);
  const [aiSummary, setAiSummary] = useState<AdminAiSummary | null>(null);
  const [usageDays, setUsageDays] = useState<7 | 30 | 90>(30);
  const [usageDrawerUser, setUsageDrawerUser] = useState<UserRow | null>(null);
  const [invites, setInvites] = useState<InviteRow[]>([]);
  const [aiProfiles, setAiProfiles] = useState<AiProfileRow[]>([]);
  const [webSearchProfiles, setWebSearchProfiles] = useState<WebSearchProfileRow[]>([]);
  const [webSearchForm, setWebSearchForm] = useState({
    id: "",
    name: "",
    resultCount: 5,
    apiKey: "",
    note: "",
    enabled: true,
    assignedUserIds: [] as string[],
  });
  const [storageSettings, setStorageSettings] = useState<StorageSettingsView | null>(null);
  const [storageUsage, setStorageUsage] = useState<StorageUsageSummary | null>(null);
  const [releases, setReleases] = useState<ReleaseRow[]>([]);
  const [githubSync, setGithubSync] = useState<GithubSyncSettingsView | null>(null);
  const [githubForm, setGithubForm] = useState({
    enabled: true,
    repoSlug: "",
    token: "",
    autoSyncIntervalMin: 10,
  });
  const [syncingGithub, setSyncingGithub] = useState(false);
  const [bugs, setBugs] = useState<BugRow[]>([]);
  const [bugFilter, setBugFilter] = useState<string>("all");

  // 弹窗与表单状态
  const [pairModal, setPairModal] = useState<{
    userName: string;
    code: string;
    qrDataUrl: string;
    expiresAt: string;
  } | null>(null);

  const [newUserForm, setNewUserForm] = useState({ name: "", email: "", password: "" });
  const [newInviteLabel, setNewInviteLabel] = useState("");
  const [newInviteMaxUses, setNewInviteMaxUses] = useState(1);

  const [assignModalUser, setAssignModalUser] = useState<UserRow | null>(null);
  const [assignSelectedIds, setAssignSelectedIds] = useState<string[]>([]);
  const [assignDefaultId, setAssignDefaultId] = useState<string>("");

  const [aiForm, setAiForm] = useState({
    id: "",
    name: "",
    protocol: "openai_compatible" as "gemini_native" | "openai_compatible",
    baseUrl: "",
    defaultModel: "",
    audioMode: "openai_input_audio" as "native_inline" | "openai_input_audio" | "openai_stt_two_stage",
    sttModel: "",
    vision: true,
    audio: true,
    streaming: true,
    stt: false,
    apiKey: "",
    note: "",
    enabled: true,
  });

  const [s3Form, setS3Form] = useState({
    enabled: true,
    endpoint: "",
    region: "auto",
    bucket: "",
    accessKeyId: "",
    secretAccessKey: "",
    publicBaseUrl: "",
    forcePathStyle: true,
    perUserQuotaMb: 200,
    apkRetentionCount: 3,
  });
  const [s3TestResult, setS3TestResult] = useState<{ ok: boolean; message: string; latencyMs: number } | null>(null);

  const [releaseForm, setReleaseForm] = useState({
    versionName: "",
    versionCode: "",
    title: "",
    changelog: "",
    forceUpdate: false,
    file: null as File | null,
  });
  const [uploadingApk, setUploadingApk] = useState(false);
  const [historyNoteForm, setHistoryNoteForm] = useState({
    versionName: "",
    versionCode: "",
    title: "",
    changelog: "",
  });

  const [expandedBugId, setExpandedBugId] = useState<string | null>(null);
  const [bugNotesDraft, setBugNotesDraft] = useState<Record<string, string>>({});

  const showToast = useCallback((kind: "ok" | "err", text: string) => {
    setToast({ kind, text });
    setTimeout(() => setToast(null), 4000);
  }, []);

  const loadAll = useCallback(async () => {
    setLoading(true);
    try {
      const tzOffsetMin = new Date().getTimezoneOffset();
      const [uRes, invRes, aiRes, wsRes, stRes, relRes, ghRes, bugRes] = await Promise.all([
        fetch(`/api/admin/users?usageDays=${usageDays}&tzOffsetMin=${tzOffsetMin}`),
        fetch("/api/admin/invites"),
        fetch("/api/admin/ai-configs"),
        fetch("/api/admin/web-search-configs"),
        fetch("/api/admin/storage"),
        fetch("/api/admin/releases"),
        fetch("/api/admin/github-sync"),
        fetch(`/api/admin/bugs?status=${encodeURIComponent(bugFilter)}`),
      ]);
      if (uRes.status === 401 || uRes.status === 403) {
        router.push("/login");
        return;
      }
      const [uData, invData, aiData, wsData, stData, relData, ghData, bugData] = await Promise.all([
        uRes.json(),
        invRes.json(),
        aiRes.json(),
        wsRes.json(),
        stRes.json(),
        relRes.json(),
        ghRes.json(),
        bugRes.json(),
      ]);
      setUsers(uData.users || []);
      setAiSummary(uData.aiSummary || null);
      setInvites(invData.invites || []);
      setAiProfiles(aiData.profiles || []);
      setWebSearchProfiles(wsData.profiles || []);
      if (stData.settings) {
        setStorageSettings(stData.settings);
        setS3Form({
          enabled: stData.settings.enabled,
          endpoint: stData.settings.endpoint || "",
          region: stData.settings.region || "auto",
          bucket: stData.settings.bucket || "",
          accessKeyId: stData.settings.accessKeyId || "",
          secretAccessKey: "",
          publicBaseUrl: stData.settings.publicBaseUrl || "",
          forcePathStyle: stData.settings.forcePathStyle,
          perUserQuotaMb: stData.settings.perUserQuotaMb || 200,
          apkRetentionCount: stData.settings.apkRetentionCount || 3,
        });
      }
      setStorageUsage(stData.usage || null);
      setReleases(relData.releases || []);
      if (ghData.settings) {
        setGithubSync(ghData.settings);
        setGithubForm((prev) => ({
          enabled: ghData.settings.enabled,
          repoSlug: ghData.settings.repoSlug || "",
          token: prev.token,
          autoSyncIntervalMin: ghData.settings.autoSyncIntervalMin || 10,
        }));
      }
      setBugs(bugData.reports || []);
    } catch (err) {
      showToast("err", err instanceof Error ? err.message : "加载后台数据失败");
    } finally {
      setLoading(false);
    }
  }, [bugFilter, router, showToast, usageDays]);

  useEffect(() => {
    loadAll();
  }, [loadAll]);

  async function handleLogout() {
    await fetch("/api/auth/sign-out", { method: "POST" });
    router.push("/login");
    router.refresh();
  }

  async function handleCreateUser(e: React.FormEvent) {
    e.preventDefault();
    const res = await fetch("/api/admin/users", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ action: "create", ...newUserForm }),
    });
    const data = await res.json();
    if (!res.ok) return showToast("err", data.error || "创建失败");
    setNewUserForm({ name: "", email: "", password: "" });
    showToast("ok", "已创建亲友账号");
    loadAll();
  }

  async function handleGeneratePairCode(u: UserRow) {
    const res = await fetch("/api/admin/users", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ action: "generate_pair_code", userId: u.id, ttlMinutes: 30 }),
    });
    const data = await res.json();
    if (!res.ok) return showToast("err", data.error || "生成配对码失败");
    setPairModal({
      userName: u.name,
      code: data.code,
      qrDataUrl: data.qrDataUrl,
      expiresAt: data.expiresAt,
    });
  }

  async function handleToggleBan(u: UserRow) {
    const res = await fetch("/api/admin/users", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ action: "toggle_ban", userId: u.id, banned: !u.banned }),
    });
    const data = await res.json();
    if (!res.ok) return showToast("err", data.error || "操作失败");
    showToast("ok", u.banned ? "已恢复账号" : "已禁用账号并撤销会话");
    loadAll();
  }

  async function handleResetPassword(u: UserRow) {
    const pw = window.prompt(`为「${u.name}」设置新密码（至少 6 位）：`);
    if (!pw || pw.length < 6) return;
    const res = await fetch("/api/admin/users", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ action: "reset_password", userId: u.id, newPassword: pw }),
    });
    const data = await res.json();
    if (!res.ok) return showToast("err", data.error || "重置失败");
    showToast("ok", "密码已更新");
  }

  function openAssignModal(u: UserRow) {
    setAssignModalUser(u);
    const ids = u.assignments.map((a) => a.profileId);
    setAssignSelectedIds(ids);
    setAssignDefaultId(u.assignments.find((a) => a.isDefault)?.profileId || ids[0] || "");
  }

  async function handleSaveAssignments() {
    if (!assignModalUser) return;
    const res = await fetch("/api/admin/users", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        action: "set_ai_assignments",
        userId: assignModalUser.id,
        profileIds: assignSelectedIds,
        defaultProfileId: assignDefaultId || null,
      }),
    });
    const data = await res.json();
    if (!res.ok) return showToast("err", data.error || "保存分配失败");
    setAssignModalUser(null);
    showToast("ok", "已更新该用户的云端 AI 配置分配");
    loadAll();
  }

  async function handleCreateInvite(e: React.FormEvent) {
    e.preventDefault();
    const res = await fetch("/api/admin/invites", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ label: newInviteLabel, maxUses: newInviteMaxUses }),
    });
    const data = await res.json();
    if (!res.ok) return showToast("err", data.error || "创建邀请码失败");
    setNewInviteLabel("");
    showToast("ok", `已生成邀请码：${data.invite.code}`);
    loadAll();
  }

  async function handleSaveAiConfig(e: React.FormEvent) {
    e.preventDefault();
    const res = await fetch("/api/admin/ai-configs", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        id: aiForm.id || undefined,
        name: aiForm.name,
        protocol: aiForm.protocol,
        baseUrl: aiForm.baseUrl,
        defaultModel: aiForm.defaultModel,
        audioMode: aiForm.audioMode,
        sttModel: aiForm.sttModel || null,
        capabilities: {
          vision: aiForm.vision,
          audio: aiForm.audio,
          streaming: aiForm.streaming,
          stt: aiForm.stt,
        },
        apiKey: aiForm.apiKey || undefined,
        note: aiForm.note,
        enabled: aiForm.enabled,
      }),
    });
    const data = await res.json();
    if (!res.ok) return showToast("err", data.error || "保存失败");
    setAiForm({
      id: "",
      name: "",
      protocol: "openai_compatible",
      baseUrl: "",
      defaultModel: "",
      audioMode: "openai_input_audio",
      sttModel: "",
      vision: true,
      audio: true,
      streaming: true,
      stt: false,
      apiKey: "",
      note: "",
      enabled: true,
    });
    showToast("ok", "云端 AI 配置已加密保存");
    loadAll();
  }

  async function handleDeleteAiConfig(id: string) {
    if (!window.confirm("确定删除此云端 AI 配置？已分配给用户的绑定也会移除。")) return;
    const res = await fetch(`/api/admin/ai-configs?id=${encodeURIComponent(id)}`, { method: "DELETE" });
    if (!res.ok) return showToast("err", "删除失败");
    showToast("ok", "已删除");
    loadAll();
  }

  async function handleSaveWebSearchConfig(e: React.FormEvent) {
    e.preventDefault();
    const res = await fetch("/api/admin/web-search-configs", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        id: webSearchForm.id || undefined,
        name: webSearchForm.name,
        providerType: "brave",
        resultCount: Number(webSearchForm.resultCount) || 5,
        apiKey: webSearchForm.apiKey || undefined,
        note: webSearchForm.note,
        enabled: webSearchForm.enabled,
        assignedUserIds: webSearchForm.assignedUserIds,
      }),
    });
    const data = await res.json();
    if (!res.ok) return showToast("err", data.error || "保存联网搜索配置失败");
    setWebSearchForm({
      id: "",
      name: "",
      resultCount: 5,
      apiKey: "",
      note: "",
      enabled: true,
      assignedUserIds: [],
    });
    showToast("ok", "云端 Brave 联网搜索配置已加密保存");
    loadAll();
  }

  async function handleDeleteWebSearchConfig(id: string) {
    if (!window.confirm("确定删除此云端联网搜索配置？已分配给用户的绑定也会移除。")) return;
    const res = await fetch(`/api/admin/web-search-configs?id=${encodeURIComponent(id)}`, {
      method: "DELETE",
    });
    if (!res.ok) return showToast("err", "删除失败");
    showToast("ok", "已删除");
    loadAll();
  }

  async function handleTestS3() {
    setS3TestResult(null);
    const res = await fetch("/api/admin/storage", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ action: "test", ...s3Form }),
    });
    const data = await res.json();
    setS3TestResult({
      ok: Boolean(data.ok),
      message: data.message || data.error || "测试失败",
      latencyMs: data.latencyMs || 0,
    });
  }

  async function handleSaveS3(e: React.FormEvent) {
    e.preventDefault();
    const res = await fetch("/api/admin/storage", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ action: "save", ...s3Form }),
    });
    const data = await res.json();
    if (!res.ok) return showToast("err", data.error || "保存 S3/R2 设置失败");
    showToast("ok", "对象存储配置已加密保存并立即生效");
    loadAll();
  }

  async function handleUploadRelease(e: React.FormEvent) {
    e.preventDefault();
    if (!releaseForm.file) return showToast("err", "请先选择要上传的 .apk 文件");
    setUploadingApk(true);
    try {
      const fd = new FormData();
      fd.append("file", releaseForm.file);
      fd.append("versionName", releaseForm.versionName);
      fd.append("versionCode", releaseForm.versionCode);
      fd.append("title", releaseForm.title || `v${releaseForm.versionName}`);
      fd.append("changelog", releaseForm.changelog);
      fd.append("forceUpdate", String(releaseForm.forceUpdate));
      const res = await fetch("/api/v1/releases/upload", { method: "POST", body: fd });
      const data = await res.json();
      if (!res.ok) throw new Error(data.error || "上传失败");
      setReleaseForm({
        versionName: "",
        versionCode: "",
        title: "",
        changelog: "",
        forceUpdate: false,
        file: null,
      });
      const prunedCount = data?.pruned?.prunedCount || 0;
      showToast(
        "ok",
        prunedCount > 0
          ? `已发布 v${data.release.versionName}，并滚动清理了 ${prunedCount} 个旧版 APK`
          : `已发布 v${data.release.versionName}`,
      );
      loadAll();
    } catch (err) {
      showToast("err", err instanceof Error ? err.message : "上传失败");
    } finally {
      setUploadingApk(false);
    }
  }

  async function handleSaveGithubSync(e: React.FormEvent) {
    e.preventDefault();
    const res = await fetch("/api/admin/github-sync", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        action: "save",
        enabled: githubForm.enabled,
        repoSlug: githubForm.repoSlug,
        token: githubForm.token || undefined,
        autoSyncIntervalMin: githubForm.autoSyncIntervalMin,
      }),
    });
    const data = await res.json();
    if (!res.ok) return showToast("err", data.error || "保存 GitHub 同步设置失败");
    setGithubForm((prev) => ({ ...prev, token: "" }));
    showToast("ok", "GitHub Release 同步设置已加密保存");
    loadAll();
  }

  async function handleTriggerGithubSync() {
    setSyncingGithub(true);
    try {
      const res = await fetch("/api/admin/github-sync", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ action: "sync" }),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.error || "同步失败");
      showToast("ok", data?.summary?.message || "GitHub Releases 同步完成");
      loadAll();
    } catch (err) {
      showToast("err", err instanceof Error ? err.message : "同步失败");
    } finally {
      setSyncingGithub(false);
    }
  }

  async function handleAddHistoryNote(e: React.FormEvent) {
    e.preventDefault();
    const res = await fetch("/api/admin/releases", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        versionName: historyNoteForm.versionName,
        versionCode: Number(historyNoteForm.versionCode),
        title: historyNoteForm.title,
        changelog: historyNoteForm.changelog,
      }),
    });
    const data = await res.json();
    if (!res.ok) return showToast("err", data.error || "添加历史说明失败");
    setHistoryNoteForm({ versionName: "", versionCode: "", title: "", changelog: "" });
    showToast("ok", "已添加历史版本更新说明（不占 APK 空间）");
    loadAll();
  }

  async function handleUpdateBug(id: string, patch: { status?: string; adminNote?: string }) {
    const res = await fetch("/api/admin/bugs", {
      method: "PATCH",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ id, ...patch }),
    });
    if (!res.ok) return showToast("err", "更新 Bug 失败");
    showToast("ok", "已更新 Bug 状态");
    loadAll();
  }

  function copyText(text: string, label: string) {
    navigator.clipboard.writeText(text).then(() => showToast("ok", `已复制${label}`));
  }

  return (
    <div className="min-h-screen bg-[#141210] text-[#F4EFE6]">
      {/* 顶栏 */}
      <header className="sticky top-0 z-20 border-b border-[#F4EFE6]/10 bg-[#141210]/95 backdrop-blur">
        <div className="mx-auto flex max-w-6xl items-center justify-between px-5 py-3.5">
          <div className="flex items-center gap-3">
            <Link href="/" className="flex items-center gap-2.5">
              <img
                src="/otter-avatar.jpg"
                alt="万事屋"
                className="h-8 w-8 rounded-full border border-[#D9A773]/40 object-cover"
              />
              <span className="text-sm font-semibold">万事屋控制台</span>
            </Link>
            <span className="hidden rounded-md bg-[#27211B] px-2 py-0.5 text-[11px] text-[#D9A773] sm:inline">
              {storageSettings?.activeDriver === "s3" ? "S3/R2 已启用" : "本地存储兜底"}
            </span>
          </div>

          <div className="flex items-center gap-3 text-xs text-[#9C9387]">
            <span className="hidden sm:inline">{currentAdmin.email}</span>
            <button
              type="button"
              onClick={loadAll}
              className="inline-flex items-center gap-1.5 rounded-lg border border-[#F4EFE6]/15 px-2.5 py-1.5 text-[#F4EFE6] hover:border-[#D9A773]/50"
            >
              <RefreshCw className={`h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`} />
              <span>刷新</span>
            </button>
            <button
              type="button"
              onClick={handleLogout}
              className="inline-flex items-center gap-1.5 rounded-lg border border-[#F4EFE6]/15 px-2.5 py-1.5 text-[#9C9387] hover:text-[#E05263]"
            >
              <LogOut className="h-3.5 w-3.5" />
              <span>退出</span>
            </button>
          </div>
        </div>

        {/* 导航 Tab */}
        <div className="mx-auto flex max-w-6xl gap-1 overflow-x-auto px-5 pb-2">
          {(
            [
              { id: "users", label: "用户与配对", icon: Users, count: users.length },
              { id: "ai", label: "云端 AI 配置", icon: Sparkles, count: aiProfiles.length },
              { id: "storage", label: "S3/R2 存储与用量", icon: HardDrive },
              { id: "releases", label: "APK 发版", icon: Package, count: releases.length },
              {
                id: "bugs",
                label: "Bug 反馈",
                icon: Bug,
                count: bugs.filter((b) => b.status === "open").length,
              },
            ] as Array<{ id: AdminTab; label: string; icon: typeof Users; count?: number }>
          ).map((item) => {
            const Icon = item.icon;
            const active = tab === item.id;
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => setTab(item.id)}
                className={`inline-flex shrink-0 items-center gap-2 rounded-xl px-3.5 py-2 text-xs font-medium transition ${
                  active
                    ? "bg-[#EFE9DE] text-[#161412]"
                    : "text-[#9C9387] hover:bg-[#1F1C18] hover:text-[#F4EFE6]"
                }`}
              >
                <Icon className="h-3.5 w-3.5" />
                <span>{item.label}</span>
                {item.count !== undefined && (
                  <span
                    className={`rounded-full px-1.5 py-0.5 text-[10px] ${
                      active ? "bg-[#161412]/15 text-[#161412]" : "bg-[#28241F] text-[#D9A773]"
                    }`}
                  >
                    {item.count}
                  </span>
                )}
              </button>
            );
          })}
        </div>
      </header>

      {/* Toast */}
      {toast && (
        <div className="fixed bottom-5 right-5 z-50 rounded-xl border border-[#F4EFE6]/15 bg-[#28241F] px-4 py-2.5 text-xs shadow-lg">
          <span className={toast.kind === "ok" ? "text-[#88B397]" : "text-[#E05263]"}>
            {toast.text}
          </span>
        </div>
      )}

      <main className="mx-auto max-w-6xl px-5 py-7">
        {/* ======================== TAB 1: USERS ======================== */}
        {tab === "users" && (
          <div className="space-y-6">
            {/* 云端 AI 总览 KPI */}
            <div className="grid gap-3 sm:grid-cols-3">
              <div className="rounded-2xl border border-[#D9A773]/35 bg-gradient-to-b from-[#D9A773]/10 to-[#1F1C18] p-4">
                <div className="text-[11px] text-[#9C9387]">{usageDays}天估算</div>
                <div className="mt-1.5 whitespace-nowrap font-mono text-xl font-bold text-[#E2B47E]">
                  {fmtEstimatedJpy(aiSummary?.estimatedCostMicroUsd ?? 0)}
                </div>
                <div className="mt-1 whitespace-nowrap font-mono text-[11px] text-[#70685E]">
                  ~{fmtEstimatedUsd(aiSummary?.estimatedCostMicroUsd ?? 0)}
                </div>
              </div>
              <div className="rounded-2xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-4">
                <div className="text-[11px] text-[#9C9387]">{usageDays}天 Token</div>
                <div className="mt-1.5 whitespace-nowrap font-mono text-xl font-bold text-[#F4EFE6]">
                  {fmtTokens(aiSummary?.totalTokens ?? 0)}
                </div>
                <div className="mt-1 whitespace-nowrap font-mono text-[11px] text-[#70685E]">
                  {aiSummary?.activeUserCount ?? 0} 人 · {aiSummary?.requestCount ?? 0} 次
                </div>
              </div>
              <div className="rounded-2xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-4">
                <div className="text-[11px] text-[#9C9387]">主力配置</div>
                <div className="mt-2 truncate text-sm font-bold text-[#F4EFE6]">
                  {aiSummary?.topProfile?.profileName ?? "暂无记录"}
                </div>
                <div className="mt-1.5 whitespace-nowrap font-mono text-[11px] text-[#70685E]">
                  {aiSummary?.topProfile
                    ? `${aiSummary.topProfile.sharePercent}% · ${aiSummary.topProfile.successRatePercent}% 成功`
                    : "等待上报"}
                </div>
              </div>
            </div>

            {/* 用户列表 */}
            <section className="rounded-2xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-5">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h2 className="text-base font-semibold">用户</h2>
                <div className="inline-flex rounded-lg border border-[#F4EFE6]/10 bg-[#12100E] p-0.5 text-[11px]">
                  {([7, 30, 90] as const).map((d) => (
                    <button
                      key={d}
                      type="button"
                      onClick={() => setUsageDays(d)}
                      className={`whitespace-nowrap rounded-md px-2.5 py-1 transition ${
                        usageDays === d
                          ? "bg-[#28241F] font-semibold text-[#E2B47E]"
                          : "text-[#9C9387] hover:text-[#F4EFE6]"
                      }`}
                    >
                      {d}天
                    </button>
                  ))}
                </div>
              </div>

              <div className="mt-4 overflow-x-auto">
                <table className="w-full text-left text-xs">
                  <thead className="border-b border-[#F4EFE6]/10 text-[#9C9387]">
                    <tr>
                      <th className="whitespace-nowrap py-2.5 pr-4">用户</th>
                      <th className="whitespace-nowrap py-2.5 pr-4">状态</th>
                      <th className="whitespace-nowrap py-2.5 pr-4">云端 AI</th>
                      <th className="whitespace-nowrap py-2.5 pr-4">{usageDays}天用量</th>
                      <th className="whitespace-nowrap py-2.5 pr-4">存储</th>
                      <th className="whitespace-nowrap py-2.5 text-right">操作</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-[#F4EFE6]/5">
                    {users.map((u) => {
                      const ai = u.aiUsage;
                      const bars = ai?.recentDailyTokens ?? [0, 0, 0, 0, 0];
                      const maxBar = Math.max(1, ...bars);
                      const isDrawerOpen = usageDrawerUser?.id === u.id;
                      return (
                        <tr
                          key={u.id}
                          onClick={() => setUsageDrawerUser(u)}
                          className={`cursor-pointer transition ${
                            isDrawerOpen ? "bg-[#D9A773]/10" : "hover:bg-[#28241F]/50"
                          }`}
                        >
                          <td className="py-3 pr-4">
                            <div className="whitespace-nowrap font-medium text-[#F4EFE6]">
                              {u.name}
                              {u.role === "admin" && (
                                <span className="ml-1.5 rounded bg-[#27211B] px-1.5 py-0.5 text-[10px] text-[#D9A773]">
                                  管理员
                                </span>
                              )}
                            </div>
                            <div className="whitespace-nowrap text-[11px] text-[#70685E]">{u.email}</div>
                          </td>
                          <td className="whitespace-nowrap py-3 pr-4">
                            {u.banned ? (
                              <span className="inline-block whitespace-nowrap rounded bg-[#E05263]/15 px-2 py-0.5 text-[11px] text-[#E05263]">
                                已禁用
                              </span>
                            ) : (
                              <span className="inline-block whitespace-nowrap rounded bg-[#88B397]/15 px-2 py-0.5 text-[11px] text-[#88B397]">
                                正常
                              </span>
                            )}
                          </td>
                          <td className="py-3 pr-4">
                            {u.assignments.length === 0 ? (
                              <span className="whitespace-nowrap text-[#70685E]">未分配</span>
                            ) : (
                              <div className="flex flex-col items-start gap-1">
                                {u.assignments.map((a) => {
                                  const p = aiProfiles.find((x) => x.id === a.profileId);
                                  return (
                                    <span
                                      key={a.profileId}
                                      className="whitespace-nowrap rounded bg-[#28241F] px-2 py-0.5 text-[11px] text-[#F4EFE6]"
                                    >
                                      {p?.name || a.profileId.slice(0, 6)}
                                      {a.isDefault ? " ★" : ""}
                                    </span>
                                  );
                                })}
                              </div>
                            )}
                          </td>
                          <td className="whitespace-nowrap py-3 pr-4">
                            <div className="inline-flex items-center gap-2">
                              <span className="font-mono font-semibold text-[#E2B47E]">
                                {fmtTokens(ai?.totalTokens ?? 0)} · {fmtEstimatedJpy(ai?.estimatedCostMicroUsd ?? 0)}
                              </span>
                              <span className="inline-flex h-3 items-end gap-0.5">
                                {bars.map((v, idx) => (
                                  <i
                                    key={idx}
                                    className="block w-[3px] rounded-sm bg-[#D9A773]/80"
                                    style={{
                                      height: `${v > 0 ? Math.max(20, Math.round((v / maxBar) * 100)) : 12}%`,
                                      opacity: v > 0 ? 0.85 : 0.2,
                                    }}
                                  />
                                ))}
                              </span>
                            </div>
                            <div className="mt-0.5 font-mono text-[10.5px] text-[#70685E]">
                              {ai?.requestCount ?? 0} 次 · {fmtRelativeTime(ai?.lastUsedAt ?? null)}
                            </div>
                          </td>
                          <td className="whitespace-nowrap py-3 pr-4">
                            <div className="font-mono text-[#9C9387]">{fmtBytes(u.storageBytes)}</div>
                            <div className="text-[10.5px] text-[#70685E]">
                              备份 {u.backupCount} · 截图 {u.screenshotCount}
                            </div>
                          </td>
                          <td
                            className="whitespace-nowrap py-3 text-right"
                            onClick={(e) => e.stopPropagation()}
                          >
                            <div className="inline-flex items-center justify-end gap-1.5">
                              <button
                                type="button"
                                onClick={() => setUsageDrawerUser(u)}
                                className={`whitespace-nowrap rounded-lg border px-2.5 py-1 text-[11px] transition ${
                                  isDrawerOpen
                                    ? "border-[#D9A773]/50 bg-[#D9A773]/15 font-semibold text-[#E2B47E]"
                                    : "border-[#F4EFE6]/15 text-[#F4EFE6] hover:border-[#D9A773]"
                                }`}
                              >
                                用量
                              </button>
                              <button
                                type="button"
                                onClick={() => handleGeneratePairCode(u)}
                                className="inline-flex items-center gap-1 whitespace-nowrap rounded-lg bg-[#EFE9DE] px-2.5 py-1 text-[11px] font-medium text-[#161412] hover:bg-[#F7F2EA]"
                              >
                                <QrCode className="h-3 w-3" />
                                配对
                              </button>
                              <button
                                type="button"
                                onClick={() => openAssignModal(u)}
                                className="whitespace-nowrap rounded-lg border border-[#F4EFE6]/15 px-2.5 py-1 text-[11px] text-[#F4EFE6] hover:border-[#D9A773]"
                              >
                                分配
                              </button>
                              <button
                                type="button"
                                onClick={() => handleResetPassword(u)}
                                className="whitespace-nowrap rounded-lg border border-[#F4EFE6]/15 px-2.5 py-1 text-[11px] text-[#9C9387] hover:text-[#F4EFE6]"
                              >
                                改密
                              </button>
                              {u.id !== currentAdmin.id && (
                                <button
                                  type="button"
                                  onClick={() => handleToggleBan(u)}
                                  className="whitespace-nowrap rounded-lg border border-[#F4EFE6]/15 px-2.5 py-1 text-[11px] text-[#9C9387] hover:text-[#E05263]"
                                >
                                  {u.banned ? "解禁" : "禁用"}
                                </button>
                              )}
                            </div>
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            </section>

            {/* 下方双栏：直接建号 + 邀请码管理 */}
            <div className="grid gap-6 lg:grid-cols-2">
              <form
                onSubmit={handleCreateUser}
                className="rounded-2xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-5 space-y-3"
              >
                <h3 className="text-sm font-semibold">直接创建亲友账号</h3>
                <p className="text-xs text-[#9C9387]">
                  建好后直接点上方「配对码」，发 6 位数字给妹妹就能免输密码一键登录。
                </p>
                <div className="grid gap-3 sm:grid-cols-2">
                  <input
                    required
                    placeholder="昵称（如：妹妹）"
                    value={newUserForm.name}
                    onChange={(e) => setNewUserForm({ ...newUserForm, name: e.target.value })}
                    className="rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 text-xs outline-none focus:border-[#D9A773]"
                  />
                  <input
                    required
                    type="email"
                    placeholder="邮箱（用于换机登录）"
                    value={newUserForm.email}
                    onChange={(e) => setNewUserForm({ ...newUserForm, email: e.target.value })}
                    className="rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 text-xs outline-none focus:border-[#D9A773]"
                  />
                </div>
                <input
                  required
                  type="password"
                  minLength={6}
                  placeholder="初始密码（至少 6 位）"
                  value={newUserForm.password}
                  onChange={(e) => setNewUserForm({ ...newUserForm, password: e.target.value })}
                  className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 text-xs outline-none focus:border-[#D9A773]"
                />
                <button
                  type="submit"
                  className="inline-flex items-center gap-1.5 rounded-xl bg-[#EFE9DE] px-4 py-2 text-xs font-semibold text-[#161412]"
                >
                  <Plus className="h-3.5 w-3.5" />
                  创建账号
                </button>
              </form>

              <div className="rounded-2xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-5">
                <h3 className="text-sm font-semibold">邀请码管理（自助注册通道）</h3>
                <form onSubmit={handleCreateInvite} className="mt-3 flex flex-wrap gap-2">
                  <input
                    placeholder="备注（如：给妹妹）"
                    value={newInviteLabel}
                    onChange={(e) => setNewInviteLabel(e.target.value)}
                    className="flex-1 rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 text-xs outline-none focus:border-[#D9A773]"
                  />
                  <input
                    type="number"
                    min={1}
                    max={50}
                    value={newInviteMaxUses}
                    onChange={(e) => setNewInviteMaxUses(Number(e.target.value) || 1)}
                    className="w-20 rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 text-xs outline-none focus:border-[#D9A773]"
                    title="可用次数"
                  />
                  <button
                    type="submit"
                    className="rounded-xl bg-[#EFE9DE] px-3.5 py-2 text-xs font-semibold text-[#161412]"
                  >
                    生成邀请码
                  </button>
                </form>

                <div className="mt-4 max-h-48 space-y-2 overflow-y-auto">
                  {invites.map((inv) => (
                    <div
                      key={inv.id}
                      className="flex items-center justify-between rounded-xl border border-[#F4EFE6]/10 bg-[#141210] px-3 py-2 text-xs"
                    >
                      <div>
                        <span className="font-mono font-medium text-[#D9A773]">{inv.code}</span>
                        {inv.label && <span className="ml-2 text-[#9C9387]">{inv.label}</span>}
                        <span className="ml-2 text-[11px] text-[#9C9387]">
                          ({inv.usedCount}/{inv.maxUses})
                        </span>
                      </div>
                      <button
                        type="button"
                        onClick={() => copyText(inv.code, "邀请码")}
                        className="rounded-lg border border-[#F4EFE6]/15 px-2 py-1 text-[11px] hover:border-[#D9A773]"
                      >
                        <Copy className="h-3 w-3" />
                      </button>
                    </div>
                  ))}
                  {invites.length === 0 && (
                    <div className="text-xs text-[#9C9387]">暂无邀请码</div>
                  )}
                </div>
              </div>
            </div>
          </div>
        )}

        {/* ======================== TAB 2: CLOUD AI ======================== */}
        {tab === "ai" && (
          <div className="space-y-6">
          <div className="grid gap-6 lg:grid-cols-[1.15fr_0.85fr]">
            <section className="rounded-2xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-5">
              <h2 className="text-base font-semibold">云端托管 AI 配置模板</h2>
              <p className="mt-1 text-xs text-[#9C9387]">
                API Key 使用服务端主密钥 AES-256-GCM 加密存库；建议填写带限额的子 Key，并在「用户与配对」里分配给具体用户。
              </p>

              <div className="mt-4 space-y-3">
                {aiProfiles.map((p) => (
                  <div
                    key={p.id}
                    className="rounded-xl border border-[#F4EFE6]/10 bg-[#141210] p-4"
                  >
                    <div className="flex items-start justify-between gap-2">
                      <div>
                        <div className="flex items-center gap-2">
                          <span className="text-sm font-medium text-[#F4EFE6]">{p.name}</span>
                          <span className="rounded bg-[#28241F] px-2 py-0.5 font-mono text-[10px] text-[#D9A773]">
                            {p.protocol}
                          </span>
                          <span className="rounded bg-[#28241F] px-2 py-0.5 text-[10px] text-[#9C9387]">
                            v{p.configVersion}
                          </span>
                          {!p.enabled && (
                            <span className="rounded bg-[#E05263]/15 px-2 py-0.5 text-[10px] text-[#E05263]">
                              已停用
                            </span>
                          )}
                        </div>
                        <div className="mt-1.5 font-mono text-[11px] text-[#9C9387]">
                          {p.baseUrl} · {p.defaultModel} · Key {p.apiKeyHint}
                        </div>
                        {p.note && <div className="mt-1 text-xs text-[#9C9387]">{p.note}</div>}
                      </div>

                      <div className="flex gap-1.5">
                        <button
                          type="button"
                          onClick={() =>
                            setAiForm({
                              id: p.id,
                              name: p.name,
                              protocol: p.protocol,
                              baseUrl: p.baseUrl,
                              defaultModel: p.defaultModel,
                              audioMode: p.audioMode,
                              sttModel: p.sttModel || "",
                              vision: p.capabilities.vision,
                              audio: p.capabilities.audio,
                              streaming: p.capabilities.streaming,
                              stt: p.capabilities.stt,
                              apiKey: "",
                              note: p.note,
                              enabled: p.enabled,
                            })
                          }
                          className="rounded-lg border border-[#F4EFE6]/15 px-2.5 py-1 text-[11px] hover:border-[#D9A773]"
                        >
                          编辑
                        </button>
                        <button
                          type="button"
                          onClick={() => handleDeleteAiConfig(p.id)}
                          className="rounded-lg border border-[#F4EFE6]/15 px-2 py-1 text-[11px] text-[#9C9387] hover:text-[#E05263]"
                        >
                          <Trash2 className="h-3.5 w-3.5" />
                        </button>
                      </div>
                    </div>
                  </div>
                ))}
                {aiProfiles.length === 0 && (
                  <div className="rounded-xl border border-dashed border-[#F4EFE6]/15 p-8 text-center text-xs text-[#9C9387]">
                    还没有云端 AI 配置，请在右侧创建一个。
                  </div>
                )}
              </div>
            </section>

            <form
              onSubmit={handleSaveAiConfig}
              className="rounded-2xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-5 space-y-3"
            >
              <div className="flex items-center justify-between">
                <h3 className="text-sm font-semibold">
                  {aiForm.id ? "编辑云端 AI 配置" : "新增云端 AI 配置"}
                </h3>
                {aiForm.id && (
                  <button
                    type="button"
                    onClick={() =>
                      setAiForm({
                        id: "",
                        name: "",
                        protocol: "openai_compatible",
                        baseUrl: "",
                        defaultModel: "",
                        audioMode: "openai_input_audio",
                        sttModel: "",
                        vision: true,
                        audio: true,
                        streaming: true,
                        stt: false,
                        apiKey: "",
                        note: "",
                        enabled: true,
                      })
                    }
                    className="text-xs text-[#9C9387] hover:text-[#F4EFE6]"
                  >
                    取消编辑
                  </button>
                )}
              </div>

              <div>
                <label className="mb-1 block text-xs text-[#9C9387]">展示名称</label>
                <input
                  required
                  placeholder="例如：Gemini Flash 亲友专用"
                  value={aiForm.name}
                  onChange={(e) => setAiForm({ ...aiForm, name: e.target.value })}
                  className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 text-xs outline-none focus:border-[#D9A773]"
                />
              </div>

              <div className="grid gap-3 sm:grid-cols-2">
                <div>
                  <label className="mb-1 block text-xs text-[#9C9387]">协议</label>
                  <select
                    value={aiForm.protocol}
                    onChange={(e) =>
                      setAiForm({
                        ...aiForm,
                        protocol: e.target.value as "gemini_native" | "openai_compatible",
                      })
                    }
                    className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 text-xs outline-none focus:border-[#D9A773]"
                  >
                    <option value="openai_compatible">OpenAI Compatible</option>
                    <option value="gemini_native">Gemini Native</option>
                  </select>
                </div>
                <div>
                  <label className="mb-1 block text-xs text-[#9C9387]">音频模式</label>
                  <select
                    value={aiForm.audioMode}
                    onChange={(e) =>
                      setAiForm({
                        ...aiForm,
                        audioMode: e.target.value as
                          | "native_inline"
                          | "openai_input_audio"
                          | "openai_stt_two_stage",
                      })
                    }
                    className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 text-xs outline-none focus:border-[#D9A773]"
                  >
                    <option value="openai_input_audio">openai_input_audio</option>
                    <option value="native_inline">native_inline (Gemini)</option>
                    <option value="openai_stt_two_stage">openai_stt_two_stage</option>
                  </select>
                </div>
              </div>

              <div>
                <label className="mb-1 block text-xs text-[#9C9387]">Base URL</label>
                <input
                  required
                  type="url"
                  placeholder="https://generativelanguage.googleapis.com 或中转站 /v1"
                  value={aiForm.baseUrl}
                  onChange={(e) => setAiForm({ ...aiForm, baseUrl: e.target.value })}
                  className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 font-mono text-xs outline-none focus:border-[#D9A773]"
                />
              </div>

              <div className="grid gap-3 sm:grid-cols-2">
                <div>
                  <label className="mb-1 block text-xs text-[#9C9387]">默认模型</label>
                  <input
                    required
                    placeholder="gemini-2.5-flash"
                    value={aiForm.defaultModel}
                    onChange={(e) => setAiForm({ ...aiForm, defaultModel: e.target.value })}
                    className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 font-mono text-xs outline-none focus:border-[#D9A773]"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs text-[#9C9387]">STT 模型（可选）</label>
                  <input
                    placeholder="whisper-1"
                    value={aiForm.sttModel}
                    onChange={(e) => setAiForm({ ...aiForm, sttModel: e.target.value })}
                    className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 font-mono text-xs outline-none focus:border-[#D9A773]"
                  />
                </div>
              </div>

              <div>
                <label className="mb-1 block text-xs text-[#9C9387]">
                  API Key {aiForm.id ? "（留空则保持原加密 Key 不变）" : "（必填，将加密存储）"}
                </label>
                <input
                  type="password"
                  required={!aiForm.id}
                  placeholder="sk-... 或 AIza..."
                  value={aiForm.apiKey}
                  onChange={(e) => setAiForm({ ...aiForm, apiKey: e.target.value })}
                  className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 font-mono text-xs outline-none focus:border-[#D9A773]"
                />
              </div>

              <div className="flex flex-wrap gap-4 pt-1 text-xs">
                {(
                  [
                    ["vision", "识图 Vision"],
                    ["audio", "音频 Audio"],
                    ["streaming", "流式 SSE"],
                    ["stt", "STT 端点"],
                    ["enabled", "启用"],
                  ] as const
                ).map(([key, label]) => (
                  <label key={key} className="inline-flex items-center gap-1.5 text-[#D8D1C5]">
                    <input
                      type="checkbox"
                      checked={aiForm[key]}
                      onChange={(e) => setAiForm({ ...aiForm, [key]: e.target.checked })}
                    />
                    {label}
                  </label>
                ))}
              </div>

              <input
                placeholder="管理员备注（如：每月限额 $5 子 Key）"
                value={aiForm.note}
                onChange={(e) => setAiForm({ ...aiForm, note: e.target.value })}
                className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 text-xs outline-none focus:border-[#D9A773]"
              />

              <button
                type="submit"
                className="w-full rounded-xl bg-[#EFE9DE] py-2.5 text-xs font-semibold text-[#161412]"
              >
                {aiForm.id ? "保存更新（客户端下次同步自动更新）" : "保存云端 AI 配置"}
              </button>
            </form>
          </div>

          <div className="grid gap-6 lg:grid-cols-[1.15fr_0.85fr]">
            <section className="rounded-2xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-5">
              <div className="flex items-center gap-2">
                <Globe className="h-4 w-4 text-[#D9A773]" />
                <h2 className="text-base font-semibold">云端联网搜索配置（Brave Search）</h2>
              </div>
              <p className="mt-1 text-xs text-[#9C9387]">
                API Key 使用服务端主密钥 AES-256-GCM 加密存库，客户端同步后可在「问问万事屋」使用 Brave 联网检索（本地设置仍优先）。
              </p>

              <div className="mt-4 space-y-3">
                {webSearchProfiles.map((p) => (
                  <div
                    key={p.id}
                    className="rounded-xl border border-[#F4EFE6]/10 bg-[#141210] p-4"
                  >
                    <div className="flex items-start justify-between gap-2">
                      <div>
                        <div className="flex items-center gap-2">
                          <span className="text-sm font-medium text-[#F4EFE6]">{p.name}</span>
                          <span className="rounded bg-[#28241F] px-2 py-0.5 font-mono text-[10px] text-[#D9A773]">
                            Brave · {p.resultCount} 条/次
                          </span>
                          {!p.enabled && (
                            <span className="rounded bg-rose-500/15 px-1.5 py-0.5 text-[10px] text-rose-300">
                              已停用
                            </span>
                          )}
                        </div>
                        <div className="mt-1 text-[11px] text-[#9C9387]">
                          Key: {p.apiKeyHint} · 版本 v{p.configVersion} · 已分配 {p.assignedUserIds.length} 人
                        </div>
                        {p.note && <div className="mt-1 text-[11px] text-[#C8B9A6]">{p.note}</div>}
                      </div>
                      <div className="flex gap-1.5">
                        <button
                          onClick={() =>
                            setWebSearchForm({
                              id: p.id,
                              name: p.name,
                              resultCount: p.resultCount,
                              apiKey: "",
                              note: p.note,
                              enabled: p.enabled,
                              assignedUserIds: p.assignedUserIds,
                            })
                          }
                          className="rounded-lg border border-[#F4EFE6]/15 px-2.5 py-1 text-[11px] text-[#E6DFD3]"
                        >
                          编辑
                        </button>
                        <button
                          onClick={() => handleDeleteWebSearchConfig(p.id)}
                          className="rounded-lg border border-rose-500/25 px-2 py-1 text-[11px] text-rose-300"
                        >
                          <Trash2 className="h-3.5 w-3.5" />
                        </button>
                      </div>
                    </div>
                  </div>
                ))}
                {webSearchProfiles.length === 0 && (
                  <div className="rounded-xl border border-dashed border-[#F4EFE6]/10 p-6 text-center text-xs text-[#9C9387]">
                    尚未添加云端 Brave 联网搜索配置。
                  </div>
                )}
              </div>
            </section>

            <form
              onSubmit={handleSaveWebSearchConfig}
              className="rounded-2xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-5 space-y-3.5"
            >
              <div className="flex items-center justify-between">
                <h2 className="text-base font-semibold">
                  {webSearchForm.id ? "编辑联网搜索配置" : "新增 Brave 联网搜索配置"}
                </h2>
                {webSearchForm.id && (
                  <button
                    type="button"
                    onClick={() =>
                      setWebSearchForm({
                        id: "",
                        name: "",
                        resultCount: 5,
                        apiKey: "",
                        note: "",
                        enabled: true,
                        assignedUserIds: [],
                      })
                    }
                    className="text-xs text-[#9C9387] hover:text-[#F4EFE6]"
                  >
                    取消编辑
                  </button>
                )}
              </div>

              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="mb-1 block text-xs text-[#9C9387]">配置名称</label>
                  <input
                    required
                    placeholder="例如：Brave 团队共享"
                    value={webSearchForm.name}
                    onChange={(e) => setWebSearchForm({ ...webSearchForm, name: e.target.value })}
                    className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 text-xs outline-none focus:border-[#D9A773]"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs text-[#9C9387]">每次返回条数 (1-10)</label>
                  <input
                    type="number"
                    min={1}
                    max={10}
                    value={webSearchForm.resultCount}
                    onChange={(e) =>
                      setWebSearchForm({
                        ...webSearchForm,
                        resultCount: Math.min(10, Math.max(1, Number(e.target.value) || 5)),
                      })
                    }
                    className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 text-xs outline-none focus:border-[#D9A773]"
                  />
                </div>
              </div>

              <div>
                <label className="mb-1 block text-xs text-[#9C9387]">
                  Brave Search API Key {webSearchForm.id ? "（留空则保持原加密 Key 不变）" : "（必填，将加密存储）"}
                </label>
                <input
                  type="password"
                  required={!webSearchForm.id}
                  placeholder="BSA..."
                  value={webSearchForm.apiKey}
                  onChange={(e) => setWebSearchForm({ ...webSearchForm, apiKey: e.target.value })}
                  className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 font-mono text-xs outline-none focus:border-[#D9A773]"
                />
              </div>

              <div>
                <label className="mb-1 block text-xs text-[#9C9387]">分配给用户（勾选后同步下发）</label>
                <div className="max-h-28 overflow-y-auto rounded-xl border border-[#F4EFE6]/10 bg-[#141210] p-2 space-y-1">
                  {users.map((u) => {
                    const checked = webSearchForm.assignedUserIds.includes(u.id);
                    return (
                      <label
                        key={u.id}
                        className="flex items-center gap-2 text-xs text-[#D8D1C5] cursor-pointer"
                      >
                        <input
                          type="checkbox"
                          checked={checked}
                          onChange={(e) => {
                            const next = e.target.checked
                              ? [...webSearchForm.assignedUserIds, u.id]
                              : webSearchForm.assignedUserIds.filter((id) => id !== u.id);
                            setWebSearchForm({ ...webSearchForm, assignedUserIds: next });
                          }}
                        />
                        <span>{u.name}</span>
                        <span className="text-[11px] text-[#9C9387]">({u.email})</span>
                      </label>
                    );
                  })}
                  {users.length === 0 && (
                    <div className="text-[11px] text-[#9C9387]">暂无用户</div>
                  )}
                </div>
              </div>

              <label className="inline-flex items-center gap-1.5 text-xs text-[#D8D1C5]">
                <input
                  type="checkbox"
                  checked={webSearchForm.enabled}
                  onChange={(e) => setWebSearchForm({ ...webSearchForm, enabled: e.target.checked })}
                />
                启用此配置
              </label>

              <input
                placeholder="管理员备注（如：每月 2,000 次免费额度）"
                value={webSearchForm.note}
                onChange={(e) => setWebSearchForm({ ...webSearchForm, note: e.target.value })}
                className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 text-xs outline-none focus:border-[#D9A773]"
              />

              <button
                type="submit"
                className="w-full rounded-xl bg-[#EFE9DE] py-2.5 text-xs font-semibold text-[#161412]"
              >
                {webSearchForm.id ? "保存更新（客户端下次同步自动更新）" : "保存云端 Brave 搜索配置"}
              </button>
            </form>
          </div>
          </div>
        )}

        {/* ======================== TAB 3: S3 / R2 STORAGE ======================== */}
        {tab === "storage" && (
          <div className="space-y-6">
            <div className="grid gap-6 lg:grid-cols-[1.1fr_0.9fr]">
              {/* Web GUI S3 / R2 配置 */}
              <form
                onSubmit={handleSaveS3}
                className="rounded-2xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-5 space-y-3.5"
              >
                <div className="flex items-center justify-between">
                  <div>
                    <h2 className="text-base font-semibold">S3 / Cloudflare R2 对象存储设置</h2>
                    <p className="mt-0.5 text-xs text-[#9C9387]">
                      直接在网页端填写并加密保存；启用后 APK、Bug 截图、按需云端备份将共用该桶并按前缀隔离。
                    </p>
                  </div>
                  <label className="inline-flex items-center gap-2 text-xs font-medium text-[#D9A773]">
                    <input
                      type="checkbox"
                      checked={s3Form.enabled}
                      onChange={(e) => setS3Form({ ...s3Form, enabled: e.target.checked })}
                    />
                    启用 S3/R2
                  </label>
                </div>

                <div>
                  <label className="mb-1 block text-xs text-[#9C9387]">
                    S3 Endpoint（Cloudflare R2 形如 https://&lt;account_id&gt;.r2.cloudflarestorage.com）
                  </label>
                  <input
                    placeholder="https://<account-id>.r2.cloudflarestorage.com"
                    value={s3Form.endpoint}
                    onChange={(e) => setS3Form({ ...s3Form, endpoint: e.target.value })}
                    className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 font-mono text-xs outline-none focus:border-[#D9A773]"
                  />
                </div>

                <div className="grid gap-3 sm:grid-cols-2">
                  <div>
                    <label className="mb-1 block text-xs text-[#9C9387]">Bucket 名称</label>
                    <input
                      placeholder="yorozuya-shared"
                      value={s3Form.bucket}
                      onChange={(e) => setS3Form({ ...s3Form, bucket: e.target.value })}
                      className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 font-mono text-xs outline-none focus:border-[#D9A773]"
                    />
                  </div>
                  <div>
                    <label className="mb-1 block text-xs text-[#9C9387]">Region（R2 填 auto）</label>
                    <input
                      placeholder="auto"
                      value={s3Form.region}
                      onChange={(e) => setS3Form({ ...s3Form, region: e.target.value })}
                      className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 font-mono text-xs outline-none focus:border-[#D9A773]"
                    />
                  </div>
                </div>

                <div className="grid gap-3 sm:grid-cols-2">
                  <div>
                    <label className="mb-1 block text-xs text-[#9C9387]">Access Key ID</label>
                    <input
                      value={s3Form.accessKeyId}
                      onChange={(e) => setS3Form({ ...s3Form, accessKeyId: e.target.value })}
                      className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 font-mono text-xs outline-none focus:border-[#D9A773]"
                    />
                  </div>
                  <div>
                    <label className="mb-1 block text-xs text-[#9C9387]">
                      Secret Access Key{" "}
                      {storageSettings?.hasSecretKey
                        ? `（已存 ${storageSettings.secretKeyHint}，留空不改）`
                        : ""}
                    </label>
                    <input
                      type="password"
                      placeholder={storageSettings?.hasSecretKey ? "留空保持现有密钥" : "输入 Secret Key"}
                      value={s3Form.secretAccessKey}
                      onChange={(e) => setS3Form({ ...s3Form, secretAccessKey: e.target.value })}
                      className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 font-mono text-xs outline-none focus:border-[#D9A773]"
                    />
                  </div>
                </div>

                <div className="grid gap-3 sm:grid-cols-2">
                  <div>
                    <label className="mb-1 block text-xs text-[#9C9387]">
                      公开访问域（可选，用于 APK 走 R2 CDN 直链）
                    </label>
                    <input
                      placeholder="https://cdn.example.com（留空则走预签名直链）"
                      value={s3Form.publicBaseUrl}
                      onChange={(e) => setS3Form({ ...s3Form, publicBaseUrl: e.target.value })}
                      className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 font-mono text-xs outline-none focus:border-[#D9A773]"
                    />
                  </div>
                  <div>
                    <label className="mb-1 block text-xs text-[#9C9387]">
                      单用户云端配额参考（MB）
                    </label>
                    <input
                      type="number"
                      min={10}
                      max={102400}
                      value={s3Form.perUserQuotaMb}
                      onChange={(e) =>
                        setS3Form({ ...s3Form, perUserQuotaMb: Number(e.target.value) || 200 })
                      }
                      className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 font-mono text-xs outline-none focus:border-[#D9A773]"
                    />
                  </div>
                </div>

                <div>
                  <label className="mb-1 block text-xs text-[#9C9387]">
                    APK 滚动保留版本数（发新版时自动删除超出数量的旧 APK 释放空间）
                  </label>
                  <input
                    type="number"
                    min={1}
                    max={20}
                    value={s3Form.apkRetentionCount}
                    onChange={(e) =>
                      setS3Form({
                        ...s3Form,
                        apkRetentionCount: Math.max(1, Math.min(20, Number(e.target.value) || 3)),
                      })
                    }
                    className="w-40 rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 font-mono text-xs outline-none focus:border-[#D9A773]"
                  />
                </div>

                <label className="inline-flex items-center gap-2 text-xs text-[#9C9387]">
                  <input
                    type="checkbox"
                    checked={s3Form.forcePathStyle}
                    onChange={(e) => setS3Form({ ...s3Form, forcePathStyle: e.target.checked })}
                  />
                  使用 Path-Style 路径（Cloudflare R2 / MinIO 推荐开启）
                </label>

                {s3TestResult && (
                  <div
                    className={`rounded-xl border px-3.5 py-2.5 text-xs ${
                      s3TestResult.ok
                        ? "border-[#88B397]/40 bg-[#88B397]/10 text-[#88B397]"
                        : "border-[#E05263]/40 bg-[#E05263]/10 text-[#E05263]"
                    }`}
                  >
                    {s3TestResult.message}（{s3TestResult.latencyMs}ms）
                  </div>
                )}

                <div className="flex flex-wrap gap-2.5 pt-1">
                  <button
                    type="button"
                    onClick={handleTestS3}
                    className="rounded-xl border border-[#F4EFE6]/15 px-4 py-2 text-xs font-medium text-[#F4EFE6] hover:border-[#D9A773]"
                  >
                    测试连通性
                  </button>
                  <button
                    type="submit"
                    className="rounded-xl bg-[#EFE9DE] px-5 py-2 text-xs font-semibold text-[#161412]"
                  >
                    保存存储配置
                  </button>
                </div>
              </form>

              {/* 全桶与按用户用量概览 */}
              <section className="rounded-2xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-5">
                <h3 className="text-base font-semibold">共享桶空间概览（近似记账）</h3>
                <p className="mt-0.5 text-xs text-[#9C9387]">
                  日常数据留在用户手机本地，这里仅统计 APK、按需云端备份与 Bug 截图占用。
                </p>

                {storageUsage && (
                  <>
                    <div className="mt-4 grid grid-cols-3 gap-3">
                      <div className="rounded-xl bg-[#141210] p-3.5">
                        <div className="text-[11px] text-[#9C9387]">APK 分发包</div>
                        <div className="mt-1 font-mono text-base font-semibold text-[#F4EFE6]">
                          {fmtBytes(storageUsage.apkBytes)}
                        </div>
                        <div className="text-[11px] text-[#9C9387]">{storageUsage.apkCount} 个</div>
                      </div>
                      <div className="rounded-xl bg-[#141210] p-3.5">
                        <div className="text-[11px] text-[#9C9387]">按需云端备份</div>
                        <div className="mt-1 font-mono text-base font-semibold text-[#D9A773]">
                          {fmtBytes(storageUsage.backupBytes)}
                        </div>
                        <div className="text-[11px] text-[#9C9387]">
                          {storageUsage.backupCount} 条
                        </div>
                      </div>
                      <div className="rounded-xl bg-[#141210] p-3.5">
                        <div className="text-[11px] text-[#9C9387]">Bug 截图</div>
                        <div className="mt-1 font-mono text-base font-semibold text-[#88B397]">
                          {fmtBytes(storageUsage.screenshotBytes)}
                        </div>
                        <div className="text-[11px] text-[#9C9387]">
                          {storageUsage.screenshotCount} 张
                        </div>
                      </div>
                    </div>

                    <div className="mt-5">
                      <div className="mb-2 text-xs font-medium text-[#D8D1C5]">
                        各用户占用明细（单人参考配额 {storageUsage.perUserQuotaMb} MB）
                      </div>
                      <div className="space-y-2.5">
                        {storageUsage.byUser.map((u) => {
                          const quotaBytes = storageUsage.perUserQuotaMb * 1024 * 1024;
                          const pct = Math.min(100, Math.round((u.totalBytes / quotaBytes) * 100));
                          return (
                            <div
                              key={u.userId}
                              className="rounded-xl border border-[#F4EFE6]/10 bg-[#141210] p-3"
                            >
                              <div className="flex items-center justify-between text-xs">
                                <span className="font-medium text-[#F4EFE6]">
                                  {u.userName}{" "}
                                  <span className="font-normal text-[#9C9387]">({u.userEmail})</span>
                                </span>
                                <span className="font-mono text-[#D9A773]">
                                  {fmtBytes(u.totalBytes)}
                                </span>
                              </div>
                              <div className="mt-2 h-1.5 overflow-hidden rounded-full bg-[#28241F]">
                                <div
                                  className="h-full rounded-full bg-[#D9A773]"
                                  style={{ width: `${Math.max(pct, u.totalBytes > 0 ? 3 : 0)}%` }}
                                />
                              </div>
                              <div className="mt-1.5 flex justify-between text-[11px] text-[#9C9387]">
                                <span>
                                  云端备份 {fmtBytes(u.backupBytes)} ({u.backupCount}) · Bug 截图{" "}
                                  {fmtBytes(u.screenshotBytes)} ({u.screenshotCount})
                                </span>
                                <span>{pct}%</span>
                              </div>
                            </div>
                          );
                        })}
                      </div>
                    </div>
                  </>
                )}
              </section>
            </div>
          </div>
        )}

        {/* ======================== TAB 4: RELEASES ======================== */}
        {tab === "releases" && (
          <div className="space-y-6">
            {/* GitHub Release 自动跟随同步 */}
            <form
              onSubmit={handleSaveGithubSync}
              className="rounded-2xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-5 space-y-3.5"
            >
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div>
                  <h2 className="text-base font-semibold">GitHub Release 自动跟随同步（推荐）</h2>
                  <p className="mt-0.5 text-xs text-[#9C9387]">
                    只需在服务端配置一次只读 PAT：最新 N 个版本的 APK 会自动拉取并转存到 R2（亲友手机免配 Token），更早的历史 Release 仅同步更新说明到官网 /changelog，零空间浪费。
                  </p>
                </div>
                <label className="inline-flex items-center gap-2 text-xs font-medium text-[#D9A773]">
                  <input
                    type="checkbox"
                    checked={githubForm.enabled}
                    onChange={(e) => setGithubForm({ ...githubForm, enabled: e.target.checked })}
                  />
                  启用自动跟随
                </label>
              </div>

              <div className="grid gap-3 md:grid-cols-[1.1fr_1.2fr_0.6fr]">
                <div>
                  <label className="mb-1 block text-xs text-[#9C9387]">GitHub 仓库（owner/repo）</label>
                  <input
                    placeholder="owner/yorozuya"
                    value={githubForm.repoSlug}
                    onChange={(e) => setGithubForm({ ...githubForm, repoSlug: e.target.value })}
                    className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 font-mono text-xs outline-none focus:border-[#D9A773]"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs text-[#9C9387]">
                    只读 GitHub Token（Contents: Read）
                    {githubSync?.hasToken ? ` · 已存 ${githubSync.tokenHint}` : ""}
                  </label>
                  <input
                    type="password"
                    placeholder={githubSync?.hasToken ? "留空保持现有 Token" : "github_pat_..."}
                    value={githubForm.token}
                    onChange={(e) => setGithubForm({ ...githubForm, token: e.target.value })}
                    className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 font-mono text-xs outline-none focus:border-[#D9A773]"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs text-[#9C9387]">自动检查间隔（分钟）</label>
                  <input
                    type="number"
                    min={1}
                    max={1440}
                    value={githubForm.autoSyncIntervalMin}
                    onChange={(e) =>
                      setGithubForm({
                        ...githubForm,
                        autoSyncIntervalMin: Math.max(1, Number(e.target.value) || 10),
                      })
                    }
                    className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 font-mono text-xs outline-none focus:border-[#D9A773]"
                  />
                </div>
              </div>

              {githubSync?.lastSyncMessage && (
                <div
                  className={`rounded-xl border px-3.5 py-2 text-xs ${
                    githubSync.lastSyncStatus === "error"
                      ? "border-[#E05263]/40 bg-[#E05263]/10 text-[#E05263]"
                      : "border-[#88B397]/40 bg-[#88B397]/10 text-[#88B397]"
                  }`}
                >
                  {githubSync.lastSyncMessage}
                  {githubSync.lastSyncedAt
                    ? `（${new Date(githubSync.lastSyncedAt).toLocaleString("zh-CN")}）`
                    : ""}
                </div>
              )}

              <div className="flex flex-wrap gap-2.5">
                <button
                  type="submit"
                  className="rounded-xl border border-[#F4EFE6]/15 px-4 py-2 text-xs font-medium text-[#F4EFE6] hover:border-[#D9A773]"
                >
                  保存同步配置
                </button>
                <button
                  type="button"
                  disabled={syncingGithub || !githubSync?.repoSlug}
                  onClick={handleTriggerGithubSync}
                  className="inline-flex items-center gap-1.5 rounded-xl bg-[#EFE9DE] px-4 py-2 text-xs font-semibold text-[#161412] disabled:opacity-50"
                >
                  <RefreshCw className={`h-3.5 w-3.5 ${syncingGithub ? "animate-spin" : ""}`} />
                  {syncingGithub ? "正在拉取 GitHub Releases 并转存 R2..." : "立即从 GitHub 同步"}
                </button>
              </div>
            </form>

          <div className="grid gap-6 lg:grid-cols-[0.9fr_1.1fr]">
            <form
              onSubmit={handleUploadRelease}
              className="rounded-2xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-5 space-y-3.5"
            >
              <h2 className="text-base font-semibold">上传并发布新版本 APK</h2>
              <p className="text-xs text-[#9C9387]">
                上传后官网首页与 Android App「检查更新」将立刻生效。也可在本地使用{" "}
                <code className="text-[#D9A773]">scripts/publish-apk.sh</code> 一键推包。
              </p>

              <div className="grid gap-3 sm:grid-cols-2">
                <div>
                  <label className="mb-1 block text-xs text-[#9C9387]">版本号 (versionName)</label>
                  <input
                    required
                    placeholder="0.1.30"
                    value={releaseForm.versionName}
                    onChange={(e) =>
                      setReleaseForm({ ...releaseForm, versionName: e.target.value })
                    }
                    className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 font-mono text-xs outline-none focus:border-[#D9A773]"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs text-[#9C9387]">构建号 (versionCode)</label>
                  <input
                    required
                    type="number"
                    min={1}
                    placeholder="31"
                    value={releaseForm.versionCode}
                    onChange={(e) =>
                      setReleaseForm({ ...releaseForm, versionCode: e.target.value })
                    }
                    className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 font-mono text-xs outline-none focus:border-[#D9A773]"
                  />
                </div>
              </div>

              <div>
                <label className="mb-1 block text-xs text-[#9C9387]">版本标题（可选）</label>
                <input
                  placeholder="v0.1.30 云端配对与反馈支持"
                  value={releaseForm.title}
                  onChange={(e) => setReleaseForm({ ...releaseForm, title: e.target.value })}
                  className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 text-xs outline-none focus:border-[#D9A773]"
                />
              </div>

              <div>
                <label className="mb-1 block text-xs text-[#9C9387]">更新日志</label>
                <textarea
                  rows={4}
                  placeholder="- 新增 6 位配对码开箱登录&#10;- 支持一键反馈问题"
                  value={releaseForm.changelog}
                  onChange={(e) => setReleaseForm({ ...releaseForm, changelog: e.target.value })}
                  className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 text-xs outline-none focus:border-[#D9A773]"
                />
              </div>

              <div>
                <label className="mb-1 block text-xs text-[#9C9387]">APK 文件</label>
                <input
                  type="file"
                  accept=".apk,application/vnd.android.package-archive"
                  onChange={(e) =>
                    setReleaseForm({ ...releaseForm, file: e.target.files?.[0] || null })
                  }
                  className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 text-xs"
                />
              </div>

              <label className="inline-flex items-center gap-2 text-xs text-[#D8D1C5]">
                <input
                  type="checkbox"
                  checked={releaseForm.forceUpdate}
                  onChange={(e) =>
                    setReleaseForm({ ...releaseForm, forceUpdate: e.target.checked })
                  }
                />
                标记为建议强制升级版本
              </label>

              <button
                type="submit"
                disabled={uploadingApk}
                className="inline-flex w-full items-center justify-center gap-2 rounded-xl bg-[#EFE9DE] py-2.5 text-xs font-semibold text-[#161412] disabled:opacity-50"
              >
                <Upload className="h-3.5 w-3.5" />
                {uploadingApk ? "正在上传并计算 SHA-256..." : "上传并发布版本"}
              </button>
            </form>

            <div className="space-y-6">
              <section className="rounded-2xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-5">
                <h2 className="text-base font-semibold">已发布版本与更新说明</h2>
                <p className="mt-0.5 text-xs text-[#9C9387]">
                  滚动清理仅删除超出保留数量的旧 APK 文件，历史更新说明会永久保留在官网 /changelog。
                </p>
                <div className="mt-4 space-y-3">
                  {releases.map((rel) => (
                    <div
                      key={rel.id}
                      className="rounded-xl border border-[#F4EFE6]/10 bg-[#141210] p-4 text-xs"
                    >
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <div>
                          <span className="text-sm font-semibold text-[#F4EFE6]">
                            v{rel.versionName}
                          </span>
                          <span className="ml-2 rounded bg-[#28241F] px-1.5 py-0.5 font-mono text-[10px] text-[#9C9387]">
                            build {rel.versionCode}
                          </span>
                          <span
                            className={`ml-2 rounded px-1.5 py-0.5 text-[10px] ${
                              rel.apkAvailable
                                ? "bg-[#27211B] text-[#D9A773]"
                                : "bg-[#28241F] text-[#9C9387]"
                            }`}
                          >
                            {rel.apkAvailable ? `${rel.storageProvider} · 可下载` : "已归档（仅文字）"}
                          </span>
                        </div>
                        <div className="flex items-center gap-1.5">
                          {rel.apkAvailable && (
                            <a
                              href={rel.downloadPath}
                              className="rounded-lg border border-[#F4EFE6]/15 px-2.5 py-1 text-[11px] hover:border-[#D9A773]"
                            >
                              下载
                            </a>
                          )}
                          <button
                            type="button"
                            onClick={async () => {
                              if (!window.confirm(`确定彻底删除 v${rel.versionName} 记录？`)) return;
                              await fetch(`/api/admin/releases?id=${encodeURIComponent(rel.id)}`, {
                                method: "DELETE",
                              });
                              loadAll();
                            }}
                            className="rounded-lg border border-[#F4EFE6]/15 px-2 py-1 text-[11px] text-[#9C9387] hover:text-[#E05263]"
                          >
                            <Trash2 className="h-3.5 w-3.5" />
                          </button>
                        </div>
                      </div>
                      <div className="mt-1.5 text-[11px] text-[#9C9387]">
                        {rel.apkAvailable ? `${fmtBytes(rel.sizeBytes)} · ` : ""}
                        {new Date(rel.publishedAt).toLocaleString("zh-CN")}
                      </div>
                      {rel.changelog && (
                        <p className="mt-2 whitespace-pre-line text-xs text-[#D8D1C5]">
                          {rel.changelog}
                        </p>
                      )}
                      {rel.apkAvailable && rel.sha256 && (
                        <div className="mt-2 break-all font-mono text-[10px] text-[#9C9387]">
                          SHA-256: {rel.sha256}
                        </div>
                      )}
                    </div>
                  ))}
                  {releases.length === 0 && (
                    <div className="rounded-xl border border-dashed border-[#F4EFE6]/15 p-8 text-center text-xs text-[#9C9387]">
                      暂无发版记录
                    </div>
                  )}
                </div>
              </section>

              <form
                onSubmit={handleAddHistoryNote}
                className="rounded-2xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-5 space-y-3"
              >
                <h3 className="text-sm font-semibold">补录历史更新说明（无需上传 APK）</h3>
                <p className="text-xs text-[#9C9387]">
                  把之前已经发过的历史版本里程碑补录到官网「更新说明」页，不占用任何 R2 存储空间。
                </p>
                <div className="grid gap-3 sm:grid-cols-2">
                  <input
                    required
                    placeholder="版本号，如 0.1.29"
                    value={historyNoteForm.versionName}
                    onChange={(e) =>
                      setHistoryNoteForm({ ...historyNoteForm, versionName: e.target.value })
                    }
                    className="rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 font-mono text-xs outline-none focus:border-[#D9A773]"
                  />
                  <input
                    required
                    type="number"
                    min={1}
                    placeholder="build 号，如 30"
                    value={historyNoteForm.versionCode}
                    onChange={(e) =>
                      setHistoryNoteForm({ ...historyNoteForm, versionCode: e.target.value })
                    }
                    className="rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 font-mono text-xs outline-none focus:border-[#D9A773]"
                  />
                </div>
                <input
                  placeholder="标题（可选）"
                  value={historyNoteForm.title}
                  onChange={(e) =>
                    setHistoryNoteForm({ ...historyNoteForm, title: e.target.value })
                  }
                  className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 text-xs outline-none focus:border-[#D9A773]"
                />
                <textarea
                  required
                  rows={3}
                  placeholder="更新亮点说明..."
                  value={historyNoteForm.changelog}
                  onChange={(e) =>
                    setHistoryNoteForm({ ...historyNoteForm, changelog: e.target.value })
                  }
                  className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3 py-2 text-xs outline-none focus:border-[#D9A773]"
                />
                <button
                  type="submit"
                  className="rounded-xl border border-[#F4EFE6]/15 px-4 py-2 text-xs font-medium text-[#F4EFE6] hover:border-[#D9A773]"
                >
                  补录到更新说明页
                </button>
              </form>
            </div>
          </div>
          </div>
        )}

        {/* ======================== TAB 5: BUG REPORTS ======================== */}
        {tab === "bugs" && (
          <section className="rounded-2xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-5">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div>
                <h2 className="text-base font-semibold">Bug 反馈收件箱</h2>
                <p className="text-xs text-[#9C9387]">
                  来自 Android App 的问题反馈，自动附带设备信息、脱敏请求日志、崩溃堆栈与用户截图。
                </p>
              </div>
              <div className="flex gap-1.5 text-xs">
                {[
                  { id: "all", label: "全部" },
                  { id: "open", label: "待处理" },
                  { id: "triaged", label: "排查中" },
                  { id: "fixed", label: "已修复" },
                  { id: "wontfix", label: "暂不处理" },
                ].map((f) => (
                  <button
                    key={f.id}
                    type="button"
                    onClick={() => setBugFilter(f.id)}
                    className={`rounded-lg px-2.5 py-1.5 transition ${
                      bugFilter === f.id
                        ? "bg-[#EFE9DE] font-medium text-[#161412]"
                        : "bg-[#141210] text-[#9C9387] hover:text-[#F4EFE6]"
                    }`}
                  >
                    {f.label}
                  </button>
                ))}
              </div>
            </div>

            <div className="mt-5 space-y-3">
              {bugs.map((b) => {
                const expanded = expandedBugId === b.id;
                const st = BUG_STATUS_LABELS[b.status] || BUG_STATUS_LABELS.open;
                return (
                  <div
                    key={b.id}
                    className="rounded-xl border border-[#F4EFE6]/10 bg-[#141210] p-4"
                  >
                    <div
                      className="flex cursor-pointer flex-wrap items-start justify-between gap-2"
                      onClick={() => setExpandedBugId(expanded ? null : b.id)}
                    >
                      <div className="space-y-1">
                        <div className="flex flex-wrap items-center gap-2 text-xs">
                          <span className={`rounded px-2 py-0.5 text-[11px] ${st.cls}`}>
                            {st.label}
                          </span>
                          <span className="rounded bg-[#28241F] px-2 py-0.5 text-[11px] text-[#D9A773]">
                            {BUG_CATEGORY_LABELS[b.category] || b.category}
                          </span>
                          <span className="font-medium text-[#F4EFE6]">{b.reporterName}</span>
                          <span className="font-mono text-[11px] text-[#9C9387]">
                            v{b.appVersion || "?"} ({b.versionCode})
                          </span>
                          <span className="text-[11px] text-[#9C9387]">
                            {new Date(b.createdAt).toLocaleString("zh-CN")}
                          </span>
                        </div>
                        <p className="text-sm text-[#F4EFE6]">{b.description}</p>
                        {b.deviceInfo && (
                          <div className="text-[11px] text-[#9C9387]">
                            设备：{b.deviceInfo}
                            {b.currentRoute ? ` · 页面：${b.currentRoute}` : ""}
                          </div>
                        )}
                      </div>

                      <div className="text-xs text-[#9C9387]">{expanded ? "收起 ▲" : "详情 ▼"}</div>
                    </div>

                    {expanded && (
                      <div className="mt-4 space-y-4 border-t border-[#F4EFE6]/10 pt-4 text-xs">
                        {/* 状态与备注 */}
                        <div className="flex flex-wrap items-center gap-2">
                          <span className="text-[#9C9387]">状态：</span>
                          {(["open", "triaged", "fixed", "wontfix"] as const).map((s) => (
                            <button
                              key={s}
                              type="button"
                              onClick={() => handleUpdateBug(b.id, { status: s })}
                              className={`rounded-lg px-2.5 py-1 ${
                                b.status === s
                                  ? "bg-[#EFE9DE] font-medium text-[#161412]"
                                  : "border border-[#F4EFE6]/15 text-[#9C9387] hover:text-[#F4EFE6]"
                              }`}
                            >
                              {BUG_STATUS_LABELS[s].label}
                            </button>
                          ))}
                        </div>

                        <div className="flex gap-2">
                          <input
                            placeholder="记录排查结论或修复版本号..."
                            value={bugNotesDraft[b.id] ?? b.adminNote}
                            onChange={(e) =>
                              setBugNotesDraft({ ...bugNotesDraft, [b.id]: e.target.value })
                            }
                            className="flex-1 rounded-xl border border-[#F4EFE6]/15 bg-[#1F1C18] px-3 py-2 text-xs outline-none focus:border-[#D9A773]"
                          />
                          <button
                            type="button"
                            onClick={() =>
                              handleUpdateBug(b.id, {
                                adminNote: bugNotesDraft[b.id] ?? b.adminNote,
                              })
                            }
                            className="rounded-xl bg-[#EFE9DE] px-3.5 py-2 font-medium text-[#161412]"
                          >
                            保存备注
                          </button>
                        </div>

                        {/* 截图预览 */}
                        {b.screenshotObjectIds.length > 0 && (
                          <div>
                            <div className="mb-2 font-medium text-[#D9A773]">
                              附带截图（{b.screenshotObjectIds.length}）
                            </div>
                            <div className="flex flex-wrap gap-3">
                              {b.screenshotObjectIds.map((objId) => (
                                <a
                                  key={objId}
                                  href={`/api/admin/objects/${objId}`}
                                  target="_blank"
                                  rel="noreferrer"
                                  className="block overflow-hidden rounded-xl border border-[#F4EFE6]/15"
                                >
                                  <img
                                    src={`/api/admin/objects/${objId}`}
                                    alt="Bug 截图"
                                    className="h-36 w-auto object-cover"
                                  />
                                </a>
                              ))}
                            </div>
                          </div>
                        )}

                        {/* 最近脱敏 AI 请求日志 */}
                        {b.recentRequestLogs.length > 0 && (
                          <div>
                            <div className="mb-2 font-medium text-[#D9A773]">
                              最近脱敏 AI 请求日志（{b.recentRequestLogs.length}）
                            </div>
                            <div className="overflow-x-auto rounded-xl border border-[#F4EFE6]/10 bg-[#1F1C18]">
                              <table className="w-full text-left text-[11px]">
                                <thead className="border-b border-[#F4EFE6]/10 text-[#9C9387]">
                                  <tr>
                                    <th className="p-2">操作</th>
                                    <th className="p-2">模型</th>
                                    <th className="p-2">状态</th>
                                    <th className="p-2">耗时</th>
                                    <th className="p-2">摘要</th>
                                  </tr>
                                </thead>
                                <tbody className="divide-y divide-[#F4EFE6]/5">
                                  {b.recentRequestLogs.map((log, i) => (
                                    <tr key={i}>
                                      <td className="p-2 font-mono">{log.operation}</td>
                                      <td className="p-2 font-mono text-[#9C9387]">
                                        {log.model || "-"}
                                      </td>
                                      <td className="p-2">
                                        <span
                                          className={
                                            log.success ? "text-[#88B397]" : "text-[#E05263]"
                                          }
                                        >
                                          {log.httpStatus ?? (log.success ? "OK" : "ERR")}
                                        </span>
                                      </td>
                                      <td className="p-2 font-mono">{log.latencyMs}ms</td>
                                      <td className="p-2 text-[#D8D1C5]">{log.summary}</td>
                                    </tr>
                                  ))}
                                </tbody>
                              </table>
                            </div>
                          </div>
                        )}

                        {/* 崩溃诊断报告 */}
                        {b.crashReport && (
                          <div>
                            <div className="mb-2 font-medium text-[#D9A773]">
                              CrashDiagnostics 诊断全文
                            </div>
                            <pre className="max-h-72 overflow-auto rounded-xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-3 font-mono text-[11px] leading-relaxed text-[#D8D1C5]">
                              {b.crashReport}
                            </pre>
                          </div>
                        )}
                      </div>
                    )}
                  </div>
                );
              })}
              {bugs.length === 0 && (
                <div className="rounded-xl border border-dashed border-[#F4EFE6]/15 p-10 text-center text-xs text-[#9C9387]">
                  当前筛选条件下暂无 Bug 反馈。
                </div>
              )}
            </div>
          </section>
        )}
      </main>

      {/* ======================== 配对码弹窗 ======================== */}
      {pairModal && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 p-4">
          <div className="w-full max-w-sm rounded-2xl border border-[#F4EFE6]/15 bg-[#1F1C18] p-6 text-center">
            <div className="flex items-center justify-between">
              <span className="text-sm font-semibold">
                「{pairModal.userName}」的一次性配对码
              </span>
              <button
                type="button"
                onClick={() => setPairModal(null)}
                className="text-[#9C9387] hover:text-[#F4EFE6]"
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            <div className="mt-5 rounded-xl bg-[#141210] py-4">
              <div className="font-mono text-3xl font-bold tracking-[0.35em] text-[#D9A773]">
                {pairModal.code}
              </div>
              <button
                type="button"
                onClick={() => copyText(pairModal.code, "配对码")}
                className="mt-2 inline-flex items-center gap-1 text-xs text-[#9C9387] hover:text-[#F4EFE6]"
              >
                <Copy className="h-3 w-3" /> 复制 6 位配对码
              </button>
            </div>

            <img
              src={pairModal.qrDataUrl}
              alt="配对二维码"
              className="mx-auto mt-4 h-44 w-44 rounded-xl bg-[#F6F2EA] p-2"
            />
            <p className="mt-3 text-xs text-[#9C9387]">
              30 分钟内有效、使用一次即作废。在 Android App「设置 → 账号与云服务」输入即可免输密码登录并自动同步 AI 配置。
            </p>
          </div>
        </div>
      )}

      {/* ======================== 分配 AI 配置弹窗 ======================== */}
      {assignModalUser && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 p-4">
          <div className="w-full max-w-md rounded-2xl border border-[#F4EFE6]/15 bg-[#1F1C18] p-6">
            <div className="flex items-center justify-between">
              <span className="text-sm font-semibold">
                为「{assignModalUser.name}」分配云端 AI 配置
              </span>
              <button
                type="button"
                onClick={() => setAssignModalUser(null)}
                className="text-[#9C9387] hover:text-[#F4EFE6]"
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            <div className="mt-4 space-y-2.5">
              {aiProfiles.map((p) => {
                const checked = assignSelectedIds.includes(p.id);
                return (
                  <div
                    key={p.id}
                    className="flex items-center justify-between rounded-xl border border-[#F4EFE6]/10 bg-[#141210] px-3.5 py-2.5 text-xs"
                  >
                    <label className="flex items-center gap-2">
                      <input
                        type="checkbox"
                        checked={checked}
                        onChange={(e) => {
                          if (e.target.checked) {
                            const next = [...assignSelectedIds, p.id];
                            setAssignSelectedIds(next);
                            if (!assignDefaultId) setAssignDefaultId(p.id);
                          } else {
                            const next = assignSelectedIds.filter((id) => id !== p.id);
                            setAssignSelectedIds(next);
                            if (assignDefaultId === p.id) setAssignDefaultId(next[0] || "");
                          }
                        }}
                      />
                      <span>
                        <strong className="text-[#F4EFE6]">{p.name}</strong>
                        <span className="ml-1.5 font-mono text-[11px] text-[#9C9387]">
                          {p.defaultModel}
                        </span>
                      </span>
                    </label>
                    {checked && (
                      <button
                        type="button"
                        onClick={() => setAssignDefaultId(p.id)}
                        className={`rounded px-2 py-0.5 text-[10px] ${
                          assignDefaultId === p.id
                            ? "bg-[#D9A773] font-semibold text-[#161412]"
                            : "border border-[#F4EFE6]/15 text-[#9C9387]"
                        }`}
                      >
                        {assignDefaultId === p.id ? "默认" : "设为默认"}
                      </button>
                    )}
                  </div>
                );
              })}
              {aiProfiles.length === 0 && (
                <div className="text-xs text-[#9C9387]">
                  请先在「云端 AI 配置」标签页创建至少一个配置模板。
                </div>
              )}
            </div>

            <div className="mt-5 flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setAssignModalUser(null)}
                className="rounded-xl border border-[#F4EFE6]/15 px-4 py-2 text-xs text-[#9C9387]"
              >
                取消
              </button>
              <button
                type="button"
                onClick={handleSaveAssignments}
                className="inline-flex items-center gap-1 rounded-xl bg-[#EFE9DE] px-4 py-2 text-xs font-semibold text-[#161412]"
              >
                <Check className="h-3.5 w-3.5" /> 保存分配
              </button>
            </div>
          </div>
        </div>
      )}

      {usageDrawerUser && (
        <AiUsageDrawer
          user={{
            id: usageDrawerUser.id,
            name: usageDrawerUser.name,
            email: usageDrawerUser.email,
          }}
          assignedCount={usageDrawerUser.assignments.length}
          days={usageDays}
          onClose={() => setUsageDrawerUser(null)}
        />
      )}
    </div>
  );
}
