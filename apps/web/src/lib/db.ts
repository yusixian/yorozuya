import {
  E2eeSyncClient,
  base64ToBytes,
  bytesToBase64,
  generateUuidV7,
  type PocketConfigRecord,
  type ProviderProfile,
  type RecordItem,
  type SyncEntityType,
  type VaultItem,
} from "@yorozuya/core";
import Dexie, { type EntityTable } from "dexie";

export interface AppSettingsRow {
  key: string;
  value: string;
}

class YorozuyaWebDb extends Dexie {
  records!: EntityTable<RecordItem, "id">;
  vaultItems!: EntityTable<VaultItem, "id">;
  pocketConfigs!: EntityTable<PocketConfigRecord, "id">;
  providers!: EntityTable<ProviderProfile, "id">;
  settings!: EntityTable<AppSettingsRow, "key">;

  constructor() {
    super("yorozuya_web_v1");
    this.version(1).stores({
      records: "id, toolType, updatedAt, deletedAt, pinned",
      vaultItems: "id, kind, updatedAt, deletedAt",
      pocketConfigs: "id, kind, updatedAt, deletedAt",
      providers: "id, isDefault, updatedAt",
      settings: "key",
    });
  }
}

export const webDb = new YorozuyaWebDb();

export type ThemeName = "yoru-kissa" | "kinari-washi";

export interface PortalSessionState {
  portalBaseUrl: string;
  bearerToken: string;
  userId: string;
  userName: string;
  userEmail: string;
}

const SETTINGS_KEYS = {
  THEME: "theme",
  PORTAL_SESSION: "portal_session",
  SYNC_SMK_B64: "sync_smk_b64",
  SYNC_CURSOR: "sync_cursor",
  SYNC_LAST_AT: "sync_last_at",
} as const;

export async function getSetting(key: string): Promise<string | null> {
  const row = await webDb.settings.get(key);
  return row?.value ?? null;
}

export async function setSetting(key: string, value: string): Promise<void> {
  await webDb.settings.put({ key, value });
}

export async function deleteSetting(key: string): Promise<void> {
  await webDb.settings.delete(key);
}

export async function getThemeSetting(): Promise<ThemeName> {
  const saved = await getSetting(SETTINGS_KEYS.THEME);
  return saved === "kinari-washi" ? "kinari-washi" : "yoru-kissa";
}

export async function saveThemeSetting(theme: ThemeName): Promise<void> {
  await setSetting(SETTINGS_KEYS.THEME, theme);
  document.documentElement.setAttribute("data-theme", theme);
}

export async function getPortalSession(): Promise<PortalSessionState | null> {
  const raw = await getSetting(SETTINGS_KEYS.PORTAL_SESSION);
  if (!raw) return null;
  try {
    return JSON.parse(raw) as PortalSessionState;
  } catch {
    return null;
  }
}

export async function savePortalSession(session: PortalSessionState | null): Promise<void> {
  if (!session) {
    await deleteSetting(SETTINGS_KEYS.PORTAL_SESSION);
    return;
  }
  await setSetting(SETTINGS_KEYS.PORTAL_SESSION, JSON.stringify(session));
}

export async function getStoredSmk(): Promise<Uint8Array | null> {
  const raw = await getSetting(SETTINGS_KEYS.SYNC_SMK_B64);
  if (!raw) return null;
  try {
    return base64ToBytes(raw);
  } catch {
    return null;
  }
}

export async function saveStoredSmk(smk: Uint8Array | null): Promise<void> {
  if (!smk) {
    await deleteSetting(SETTINGS_KEYS.SYNC_SMK_B64);
    return;
  }
  await setSetting(SETTINGS_KEYS.SYNC_SMK_B64, bytesToBase64(smk));
}

export async function seedDemoDataIfEmpty(): Promise<void> {
  const existingVault = await webDb.vaultItems.count();
  if (existingVault === 0) {
    const now = new Date().toISOString();
    await webDb.vaultItems.add({
      id: generateUuidV7(),
      kind: "address_card",
      title: "自宅住所（示例模板）",
      subtitle: "点击编辑为自己的日本住址与片假名姓名",
      fields: [
        { key: "postal", label: "郵便番号", value: "154-0004" },
        { key: "address", label: "住所（日文）", value: "東京都世田谷区太子堂1-2-3 メゾン桜201" },
        { key: "kana", label: "フリガナ", value: "ヤマダ ハナコ" },
        { key: "phone", label: "電話番号", value: "090-0000-0000", sensitive: true },
      ],
      attachments: [],
      notes: "填表、网购、役所手续一键复制；开启 E2EE 后加密同步到四端。",
      createdAt: now,
      updatedAt: now,
      deletedAt: null,
    });
  }
}

export async function runFullE2eeSync(): Promise<{
  pulled: number;
  pushed: number;
  cursor: string;
}> {
  const session = await getPortalSession();
  const smk = await getStoredSmk();
  if (!session || !smk) {
    throw new Error("请先登录 Portal 并配置 E2EE 同步密钥");
  }

  const client = new E2eeSyncClient({
    portalBaseUrl: session.portalBaseUrl,
    userId: session.userId,
    smk,
    bearerToken: session.bearerToken,
  });

  // 1. Pull remote changes
  let cursor = (await getSetting(SETTINGS_KEYS.SYNC_CURSOR)) || "0";
  let pulled = 0;
  let hasMore = true;

  while (hasMore) {
    const res = await client.pullAndDecrypt(cursor, 200);
    cursor = res.nextCursor;
    hasMore = res.hasMore;
    for (const item of res.items) {
      pulled += 1;
      if (item.envelope.entityType === "record") {
        const rec = item.payload as RecordItem;
        const local = await webDb.records.get(rec.id);
        if (!local || local.updatedAt <= rec.updatedAt) {
          await webDb.records.put({ ...rec, deletedAt: item.envelope.deletedAt });
        }
      } else if (item.envelope.entityType === "vault_item") {
        const v = item.payload as VaultItem;
        const local = await webDb.vaultItems.get(v.id);
        if (!local || local.updatedAt <= v.updatedAt) {
          await webDb.vaultItems.put({ ...v, deletedAt: item.envelope.deletedAt });
        }
      } else if (item.envelope.entityType === "pocket_config") {
        const p = item.payload as PocketConfigRecord;
        const local = await webDb.pocketConfigs.get(p.id);
        if (!local || local.updatedAt <= p.updatedAt) {
          await webDb.pocketConfigs.put({ ...p, deletedAt: item.envelope.deletedAt });
        }
      }
    }
  }

  // 2. Push local records, vault items & pocket configs
  const [records, vaultItems, pocketConfigs] = await Promise.all([
    webDb.records.toArray(),
    webDb.vaultItems.toArray(),
    webDb.pocketConfigs.toArray(),
  ]);

  const toPush: Array<{
    id: string;
    entityType: SyncEntityType;
    payload: unknown;
    updatedAt: string;
    deletedAt: string | null;
  }> = [
    ...records.map((r) => ({
      id: r.id,
      entityType: "record" as const,
      payload: r,
      updatedAt: r.updatedAt,
      deletedAt: r.deletedAt,
    })),
    ...vaultItems.map((v) => ({
      id: v.id,
      entityType: "vault_item" as const,
      payload: v,
      updatedAt: v.updatedAt,
      deletedAt: v.deletedAt,
    })),
    ...pocketConfigs.map((p) => ({
      id: p.id,
      entityType: "pocket_config" as const,
      payload: p,
      updatedAt: p.updatedAt,
      deletedAt: p.deletedAt,
    })),
  ];

  let pushed = 0;
  if (toPush.length > 0) {
    const pushRes = await client.encryptAndPush(toPush);
    pushed = pushRes.accepted;
    if (BigInt(pushRes.serverCursor) > BigInt(cursor)) {
      cursor = pushRes.serverCursor;
    }
  }

  await setSetting(SETTINGS_KEYS.SYNC_CURSOR, cursor);
  await setSetting(SETTINGS_KEYS.SYNC_LAST_AT, new Date().toISOString());

  return { pulled, pushed, cursor };
}
