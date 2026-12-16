import {
  bigint,
  bigserial,
  boolean,
  index,
  integer,
  jsonb,
  pgTable,
  text,
  timestamp,
  uniqueIndex,
} from "drizzle-orm/pg-core";

// ============================================================================
// Better Auth 核心表（PostgreSQL）
// ============================================================================

export const user = pgTable("user", {
  id: text("id").primaryKey(),
  name: text("name").notNull(),
  email: text("email").notNull().unique(),
  emailVerified: boolean("email_verified").notNull().default(false),
  image: text("image"),
  role: text("role").notNull().default("user"),
  banned: boolean("banned").notNull().default(false),
  banReason: text("ban_reason"),
  banExpires: timestamp("ban_expires"),
  createdAt: timestamp("created_at").notNull().defaultNow(),
  updatedAt: timestamp("updated_at").notNull().defaultNow(),
});

export const session = pgTable(
  "session",
  {
    id: text("id").primaryKey(),
    expiresAt: timestamp("expires_at").notNull(),
    token: text("token").notNull().unique(),
    createdAt: timestamp("created_at").notNull().defaultNow(),
    updatedAt: timestamp("updated_at").notNull().defaultNow(),
    ipAddress: text("ip_address"),
    userAgent: text("user_agent"),
    impersonatedBy: text("impersonated_by"),
    userId: text("user_id")
      .notNull()
      .references(() => user.id, { onDelete: "cascade" }),
  },
  (table) => [index("session_user_id_idx").on(table.userId)],
);

export const account = pgTable(
  "account",
  {
    id: text("id").primaryKey(),
    accountId: text("account_id").notNull(),
    providerId: text("provider_id").notNull(),
    userId: text("user_id")
      .notNull()
      .references(() => user.id, { onDelete: "cascade" }),
    accessToken: text("access_token"),
    refreshToken: text("refresh_token"),
    idToken: text("id_token"),
    accessTokenExpiresAt: timestamp("access_token_expires_at"),
    refreshTokenExpiresAt: timestamp("refresh_token_expires_at"),
    scope: text("scope"),
    password: text("password"),
    createdAt: timestamp("created_at").notNull().defaultNow(),
    updatedAt: timestamp("updated_at").notNull().defaultNow(),
  },
  (table) => [index("account_user_id_idx").on(table.userId)],
);

export const verification = pgTable("verification", {
  id: text("id").primaryKey(),
  identifier: text("identifier").notNull(),
  value: text("value").notNull(),
  expiresAt: timestamp("expires_at").notNull(),
  createdAt: timestamp("created_at").defaultNow(),
  updatedAt: timestamp("updated_at").defaultNow(),
});

// ============================================================================
// 业务表：邀请码、极速配对码、云端 AI 配置、S3/R2 存储、APK 版本、Bug 收集、按需备份
// ============================================================================

export const inviteCodes = pgTable("invite_codes", {
  id: text("id").primaryKey(),
  code: text("code").notNull().unique(),
  label: text("label").notNull().default(""),
  maxUses: integer("max_uses").notNull().default(1),
  usedCount: integer("used_count").notNull().default(0),
  active: boolean("active").notNull().default(true),
  expiresAt: timestamp("expires_at"),
  createdBy: text("created_by").references(() => user.id, { onDelete: "set null" }),
  createdAt: timestamp("created_at").notNull().defaultNow(),
});

export const pairTokens = pgTable(
  "pair_tokens",
  {
    id: text("id").primaryKey(),
    userId: text("user_id")
      .notNull()
      .references(() => user.id, { onDelete: "cascade" }),
    codeHash: text("code_hash").notNull().unique(),
    expiresAt: timestamp("expires_at").notNull(),
    consumedAt: timestamp("consumed_at"),
    createdBy: text("created_by").references(() => user.id, { onDelete: "set null" }),
    createdAt: timestamp("created_at").notNull().defaultNow(),
  },
  (table) => [index("pair_tokens_user_id_idx").on(table.userId)],
);

export interface CloudCapabilitiesJson {
  vision: boolean;
  audio: boolean;
  streaming: boolean;
  stt: boolean;
}

export const cloudAiProfiles = pgTable("cloud_ai_profiles", {
  id: text("id").primaryKey(),
  name: text("name").notNull(),
  protocol: text("protocol").notNull(), // "gemini_native" | "openai_compatible"
  baseUrl: text("base_url").notNull(),
  defaultModel: text("default_model").notNull(),
  audioMode: text("audio_mode").notNull().default("openai_input_audio"),
  sttModel: text("stt_model"),
  capabilities: jsonb("capabilities").$type<CloudCapabilitiesJson>().notNull(),
  extraHeaders: jsonb("extra_headers").$type<Record<string, string>>().notNull().default({}),
  encryptedApiKey: text("encrypted_api_key").notNull(),
  apiKeyHint: text("api_key_hint").notNull().default("••••••••"),
  note: text("note").notNull().default(""),
  enabled: boolean("enabled").notNull().default(true),
  configVersion: integer("config_version").notNull().default(1),
  createdAt: timestamp("created_at").notNull().defaultNow(),
  updatedAt: timestamp("updated_at").notNull().defaultNow(),
});

export const userAiAssignments = pgTable(
  "user_ai_assignments",
  {
    id: text("id").primaryKey(),
    userId: text("user_id")
      .notNull()
      .references(() => user.id, { onDelete: "cascade" }),
    profileId: text("profile_id")
      .notNull()
      .references(() => cloudAiProfiles.id, { onDelete: "cascade" }),
    isDefault: boolean("is_default").notNull().default(false),
    active: boolean("active").notNull().default(true),
    createdAt: timestamp("created_at").notNull().defaultNow(),
    updatedAt: timestamp("updated_at").notNull().defaultNow(),
  },
  (table) => [
    uniqueIndex("user_ai_assignment_unique_idx").on(table.userId, table.profileId),
    index("user_ai_assignment_user_idx").on(table.userId),
  ],
);

/**
 * Web GUI 可动态配置的 S3 / Cloudflare R2 对象存储设置（单行主键 id = "default"）。
 */
export const storageSettings = pgTable("storage_settings", {
  id: text("id").primaryKey(),
  enabled: boolean("enabled").notNull().default(false),
  endpoint: text("endpoint").notNull().default(""),
  region: text("region").notNull().default("auto"),
  bucket: text("bucket").notNull().default(""),
  accessKeyId: text("access_key_id").notNull().default(""),
  encryptedSecretAccessKey: text("encrypted_secret_access_key").notNull().default(""),
  secretKeyHint: text("secret_key_hint").notNull().default(""),
  publicBaseUrl: text("public_base_url").notNull().default(""),
  forcePathStyle: boolean("force_path_style").notNull().default(true),
  perUserQuotaMb: integer("per_user_quota_mb").notNull().default(200),
  apkRetentionCount: integer("apk_retention_count").notNull().default(3),
  updatedAt: timestamp("updated_at").notNull().defaultNow(),
});

/**
 * 共用桶文件记账表：跟踪每个对象归属用户与大致字节数，用于管理员按人查看存储用量。
 */
export const storageObjects = pgTable(
  "storage_objects",
  {
    id: text("id").primaryKey(),
    ownerUserId: text("owner_user_id").references(() => user.id, { onDelete: "set null" }),
    kind: text("kind").notNull(), // "apk" | "bug_screenshot" | "user_backup"
    provider: text("provider").notNull(), // "s3" | "local"
    storageKey: text("storage_key").notNull().unique(),
    fileName: text("file_name").notNull(),
    mimeType: text("mime_type").notNull(),
    sizeBytes: bigint("size_bytes", { mode: "number" }).notNull(),
    sha256: text("sha256").notNull().default(""),
    refId: text("ref_id"),
    createdAt: timestamp("created_at").notNull().defaultNow(),
    deletedAt: timestamp("deleted_at"),
  },
  (table) => [
    index("storage_objects_owner_idx").on(table.ownerUserId),
    index("storage_objects_kind_idx").on(table.kind),
  ],
);

export const appReleases = pgTable(
  "app_releases",
  {
    id: text("id").primaryKey(),
    channel: text("channel").notNull().default("stable"),
    versionName: text("version_name").notNull(),
    versionCode: integer("version_code").notNull().unique(),
    gitSha: text("git_sha").notNull().default(""),
    title: text("title").notNull().default(""),
    changelog: text("changelog").notNull().default(""),
    storageObjectId: text("storage_object_id").references(() => storageObjects.id, {
      onDelete: "set null",
    }),
    storageProvider: text("storage_provider").notNull().default("local"),
    storageKey: text("storage_key").notNull(),
    fileName: text("file_name").notNull(),
    sizeBytes: bigint("size_bytes", { mode: "number" }).notNull(),
    sha256: text("sha256").notNull(),
    apkAvailable: boolean("apk_available").notNull().default(true),
    sourceTag: text("source_tag").notNull().default(""),
    forceUpdate: boolean("force_update").notNull().default(false),
    published: boolean("published").notNull().default(true),
    publishedAt: timestamp("published_at").notNull().defaultNow(),
    createdAt: timestamp("created_at").notNull().defaultNow(),
    updatedAt: timestamp("updated_at").notNull().defaultNow(),
  },
  (table) => [index("app_releases_channel_pub_idx").on(table.channel, table.published)],
);

/**
 * 增量更新补丁表（.ydp）：仅保留最新稳定版的补丁集，旧版补丁在新版发布后自动物理清理。
 */
export const appReleaseDeltas = pgTable(
  "app_release_deltas",
  {
    id: text("id").primaryKey(),
    releaseId: text("release_id")
      .notNull()
      .references(() => appReleases.id, { onDelete: "cascade" }),
    storageObjectId: text("storage_object_id").references(() => storageObjects.id, {
      onDelete: "set null",
    }),
    storageProvider: text("storage_provider").notNull().default("local"),
    storageKey: text("storage_key").notNull(),
    fileName: text("file_name").notNull(),
    sizeBytes: bigint("size_bytes", { mode: "number" }).notNull(),
    sha256: text("sha256").notNull().default(""),
    createdAt: timestamp("created_at").notNull().defaultNow(),
  },
  (table) => [index("app_release_deltas_release_idx").on(table.releaseId)],
);

/**
 * GitHub Release 自动跟随同步配置（单行 id = "default"）。
 * 使用只读 GitHub PAT 定时拉取最新 N 个 APK 转存至 R2，并同步所有历史更新说明到官网 /changelog。
 */
export const githubSyncSettings = pgTable("github_sync_settings", {
  id: text("id").primaryKey(),
  enabled: boolean("enabled").notNull().default(false),
  repoSlug: text("repo_slug").notNull().default(""),
  encryptedToken: text("encrypted_token").notNull().default(""),
  tokenHint: text("token_hint").notNull().default(""),
  autoSyncIntervalMin: integer("auto_sync_interval_min").notNull().default(10),
  lastSyncedAt: timestamp("last_synced_at"),
  lastSyncStatus: text("last_sync_status").notNull().default("idle"),
  lastSyncMessage: text("last_sync_message").notNull().default(""),
  updatedAt: timestamp("updated_at").notNull().defaultNow(),
});

export interface BugRequestLogItem {
  operation: string;
  protocol: string;
  model?: string | null;
  httpStatus?: number | null;
  success: boolean;
  latencyMs: number;
  summary: string;
  createdAt: string;
}

export const bugReports = pgTable(
  "bug_reports",
  {
    id: text("id").primaryKey(),
    userId: text("user_id").references(() => user.id, { onDelete: "set null" }),
    reporterName: text("reporter_name").notNull().default(""),
    category: text("category").notNull(),
    description: text("description").notNull(),
    status: text("status").notNull().default("open"), // "open" | "triaged" | "fixed" | "wontfix"
    appVersion: text("app_version").notNull().default(""),
    versionCode: integer("version_code").notNull().default(0),
    gitSha: text("git_sha").notNull().default(""),
    deviceInfo: text("device_info").notNull().default(""),
    currentRoute: text("current_route").notNull().default(""),
    crashReport: text("crash_report").notNull().default(""),
    recentRequestLogs: jsonb("recent_request_logs").$type<BugRequestLogItem[]>().notNull().default([]),
    screenshotObjectIds: jsonb("screenshot_object_ids").$type<string[]>().notNull().default([]),
    adminNote: text("admin_note").notNull().default(""),
    createdAt: timestamp("created_at").notNull().defaultNow(),
    updatedAt: timestamp("updated_at").notNull().defaultNow(),
  },
  (table) => [
    index("bug_reports_status_idx").on(table.status),
    index("bug_reports_created_idx").on(table.createdAt),
  ],
);

/**
 * 按需云端备份记录（默认存本地，用户手动选择重要记录备份到云端）。
 */
export const userBackups = pgTable(
  "user_backups",
  {
    id: text("id").primaryKey(),
    userId: text("user_id")
      .notNull()
      .references(() => user.id, { onDelete: "cascade" }),
    clientRecordId: text("client_record_id").notNull(),
    toolType: text("tool_type").notNull(),
    title: text("title").notNull(),
    summary: text("summary").notNull().default(""),
    payloadJson: text("payload_json").notNull(),
    attachmentObjectIds: jsonb("attachment_object_ids").$type<string[]>().notNull().default([]),
    totalBytes: bigint("total_bytes", { mode: "number" }).notNull().default(0),
    createdAt: timestamp("created_at").notNull().defaultNow(),
    updatedAt: timestamp("updated_at").notNull().defaultNow(),
    deletedAt: timestamp("deleted_at"),
  },
  (table) => [
    uniqueIndex("user_backups_user_record_idx").on(table.userId, table.clientRecordId),
    index("user_backups_user_idx").on(table.userId),
  ],
);

/**
 * 云端 AI 脱敏用量流水表：仅记录模型、Token 消耗、估算费用、耗时与状态，严禁存储 Prompt 或媒体正文。
 */
export const aiUsageEvents = pgTable(
  "ai_usage_events",
  {
    id: text("id").primaryKey(),
    userId: text("user_id")
      .notNull()
      .references(() => user.id, { onDelete: "cascade" }),
    cloudProfileId: text("cloud_profile_id").references(() => cloudAiProfiles.id, {
      onDelete: "set null",
    }),
    profileName: text("profile_name").notNull().default(""),
    protocol: text("protocol").notNull().default("openai_compatible"),
    model: text("model").notNull().default(""),
    operation: text("operation").notNull().default("chat_stream"),
    scene: text("scene").notNull().default("other"),
    success: boolean("success").notNull().default(true),
    httpStatus: integer("http_status"),
    latencyMs: integer("latency_ms").notNull().default(0),
    inputTokens: integer("input_tokens").notNull().default(0),
    outputTokens: integer("output_tokens").notNull().default(0),
    estimatedCostMicroUsd: bigint("estimated_cost_micro_usd", { mode: "number" }).notNull().default(0),
    occurredAt: timestamp("occurred_at").notNull(),
    createdAt: timestamp("created_at").notNull().defaultNow(),
  },
  (table) => [
    index("ai_usage_events_user_occurred_idx").on(table.userId, table.occurredAt),
    index("ai_usage_events_profile_idx").on(table.cloudProfileId),
    index("ai_usage_events_occurred_idx").on(table.occurredAt),
  ],
);

/**
 * 云端下发的地图 / Google Places 配置（与 cloudAiProfiles 同源，API Key 经 AES-256-GCM 加密存储）。
 */
export const cloudMapProfiles = pgTable("cloud_map_profiles", {
  id: text("id").primaryKey(),
  name: text("name").notNull(),
  providerType: text("provider_type").notNull().default("google_places_new"), // "google_places_new" | "photon_osm"
  fieldTier: text("field_tier").notNull().default("pro"), // "pro" | "enterprise"
  fallbackToOsm: boolean("fallback_to_osm").notNull().default(true),
  encryptedApiKey: text("encrypted_api_key").notNull(),
  apiKeyHint: text("api_key_hint").notNull().default("••••••••"),
  note: text("note").notNull().default(""),
  enabled: boolean("enabled").notNull().default(true),
  configVersion: integer("config_version").notNull().default(1),
  createdAt: timestamp("created_at").notNull().defaultNow(),
  updatedAt: timestamp("updated_at").notNull().defaultNow(),
});

export const userMapAssignments = pgTable(
  "user_map_assignments",
  {
    id: text("id").primaryKey(),
    userId: text("user_id")
      .notNull()
      .references(() => user.id, { onDelete: "cascade" }),
    profileId: text("profile_id")
      .notNull()
      .references(() => cloudMapProfiles.id, { onDelete: "cascade" }),
    isDefault: boolean("is_default").notNull().default(false),
    active: boolean("active").notNull().default(true),
    createdAt: timestamp("created_at").notNull().defaultNow(),
    updatedAt: timestamp("updated_at").notNull().defaultNow(),
  },
  (table) => [
    uniqueIndex("user_map_assignment_unique_idx").on(table.userId, table.profileId),
    index("user_map_assignment_user_idx").on(table.userId),
  ],
);

/**
 * 云端 Places 脱敏用量流水表：仅记录 SKU 档位、场景、耗时与状态，严禁存储查询关键词或地址正文。
 */
export const mapUsageEvents = pgTable(
  "map_usage_events",
  {
    id: text("id").primaryKey(),
    userId: text("user_id")
      .notNull()
      .references(() => user.id, { onDelete: "cascade" }),
    cloudProfileId: text("cloud_profile_id").references(() => cloudMapProfiles.id, {
      onDelete: "set null",
    }),
    skuTier: text("sku_tier").notNull().default("pro"), // "pro" | "enterprise" | "autocomplete" | "osm_fallback"
    scene: text("scene").notNull().default("other"),
    success: boolean("success").notNull().default(true),
    httpStatus: integer("http_status"),
    latencyMs: integer("latency_ms").notNull().default(0),
    occurredAt: timestamp("occurred_at").notNull(),
    createdAt: timestamp("created_at").notNull().defaultNow(),
  },
  (table) => [
    index("map_usage_events_user_occurred_idx").on(table.userId, table.occurredAt),
    index("map_usage_events_profile_idx").on(table.cloudProfileId),
  ],
);

/**
 * 云端下发的联网搜索配置（Brave Search 等，API Key 经 AES-256-GCM 加密存储）。
 */
export const cloudWebSearchProfiles = pgTable("cloud_web_search_profiles", {
  id: text("id").primaryKey(),
  name: text("name").notNull(),
  providerType: text("provider_type").notNull().default("brave"), // "brave"
  resultCount: integer("result_count").notNull().default(5),
  encryptedApiKey: text("encrypted_api_key").notNull(),
  apiKeyHint: text("api_key_hint").notNull().default("••••••••"),
  note: text("note").notNull().default(""),
  enabled: boolean("enabled").notNull().default(true),
  configVersion: integer("config_version").notNull().default(1),
  createdAt: timestamp("created_at").notNull().defaultNow(),
  updatedAt: timestamp("updated_at").notNull().defaultNow(),
});

export const userWebSearchAssignments = pgTable(
  "user_web_search_assignments",
  {
    id: text("id").primaryKey(),
    userId: text("user_id")
      .notNull()
      .references(() => user.id, { onDelete: "cascade" }),
    profileId: text("profile_id")
      .notNull()
      .references(() => cloudWebSearchProfiles.id, { onDelete: "cascade" }),
    isDefault: boolean("is_default").notNull().default(false),
    active: boolean("active").notNull().default(true),
    createdAt: timestamp("created_at").notNull().defaultNow(),
    updatedAt: timestamp("updated_at").notNull().defaultNow(),
  },
  (table) => [
    uniqueIndex("user_web_search_assignment_unique_idx").on(table.userId, table.profileId),
    index("user_web_search_assignment_user_idx").on(table.userId),
  ],
);

/**
 * 端到端加密（E2EE）增量同步密文信封表（服务端永不接触明文）。
 */
export const encryptedSyncItems = pgTable(
  "encrypted_sync_items",
  {
    serverSeq: bigserial("server_seq", { mode: "bigint" }).primaryKey(),
    userId: text("user_id")
      .notNull()
      .references(() => user.id, { onDelete: "cascade" }),
    entityId: text("entity_id").notNull(),
    entityType: text("entity_type").notNull(), // "record" | "vault_item" | "pocket_config"
    keyVersion: integer("key_version").notNull().default(1),
    ivBase64: text("iv_base64").notNull(),
    ciphertextBase64: text("ciphertext_base64").notNull(),
    ciphertextSha256: text("ciphertext_sha256").notNull(),
    updatedAt: timestamp("updated_at").notNull(),
    deletedAt: timestamp("deleted_at"),
    createdAt: timestamp("created_at").notNull().defaultNow(),
  },
  (table) => [
    uniqueIndex("encrypted_sync_items_user_entity_uidx").on(
      table.userId,
      table.entityType,
      table.entityId,
    ),
    index("encrypted_sync_items_user_seq_idx").on(table.userId, table.serverSeq),
  ],
);

/**
 * 客户端已加密的不可变二进制附件索引表（密文体存于 S3/R2 或本地目录）。
 */
export const encryptedSyncBlobs = pgTable(
  "encrypted_sync_blobs",
  {
    id: text("id").primaryKey(),
    userId: text("user_id")
      .notNull()
      .references(() => user.id, { onDelete: "cascade" }),
    storageObjectId: text("storage_object_id").references(() => storageObjects.id, {
      onDelete: "set null",
    }),
    keyVersion: integer("key_version").notNull().default(1),
    ivBase64: text("iv_base64").notNull(),
    ciphertextSha256: text("ciphertext_sha256").notNull(),
    sizeBytes: bigint("size_bytes", { mode: "number" }).notNull(),
    createdAt: timestamp("created_at").notNull().defaultNow(),
  },
  (table) => [index("encrypted_sync_blobs_user_idx").on(table.userId)],
);

/**
 * 一次性 ECDH 密钥配对中转表（TTL 120s，读后即焚）。
 */
export const syncKeyHandoffs = pgTable(
  "sync_key_handoffs",
  {
    code: text("code").primaryKey(),
    userId: text("user_id")
      .notNull()
      .references(() => user.id, { onDelete: "cascade" }),
    senderPublicKeyX963Base64: text("sender_public_key_x963_base64").notNull(),
    ivBase64: text("iv_base64").notNull(),
    ciphertextBase64: text("ciphertext_base64").notNull(),
    expiresAt: timestamp("expires_at").notNull(),
    consumedAt: timestamp("consumed_at"),
    createdAt: timestamp("created_at").notNull().defaultNow(),
  },
  (table) => [index("sync_key_handoffs_user_idx").on(table.userId)],
);
