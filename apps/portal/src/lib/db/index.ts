import { drizzle } from "drizzle-orm/node-postgres";
import { Pool } from "pg";
import * as schema from "./schema";

const globalForDb = globalThis as unknown as {
  __yorozuyaPool?: Pool;
  __yorozuyaSchemaReady?: Promise<void>;
};

export function getPool(): Pool {
  if (!globalForDb.__yorozuyaPool) {
    const connectionString = process.env.DATABASE_URL;
    if (!connectionString) {
      throw new Error("缺少环境变量 DATABASE_URL");
    }
    globalForDb.__yorozuyaPool = new Pool({
      connectionString,
      max: 10,
      idleTimeoutMillis: 30_000,
    });
  }
  return globalForDb.__yorozuyaPool;
}

export const db = new Proxy({} as ReturnType<typeof drizzle<typeof schema>>, {
  get(_target, prop) {
    const instance = drizzle(getPool(), { schema });
    return Reflect.get(instance, prop);
  },
});

const INIT_SQL = `
CREATE TABLE IF NOT EXISTS "user" (
  "id" text PRIMARY KEY NOT NULL,
  "name" text NOT NULL,
  "email" text NOT NULL UNIQUE,
  "email_verified" boolean NOT NULL DEFAULT false,
  "image" text,
  "role" text NOT NULL DEFAULT 'user',
  "banned" boolean NOT NULL DEFAULT false,
  "ban_reason" text,
  "ban_expires" timestamp,
  "created_at" timestamp NOT NULL DEFAULT now(),
  "updated_at" timestamp NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS "session" (
  "id" text PRIMARY KEY NOT NULL,
  "expires_at" timestamp NOT NULL,
  "token" text NOT NULL UNIQUE,
  "created_at" timestamp NOT NULL DEFAULT now(),
  "updated_at" timestamp NOT NULL DEFAULT now(),
  "ip_address" text,
  "user_agent" text,
  "impersonated_by" text,
  "user_id" text NOT NULL REFERENCES "user"("id") ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS "session_user_id_idx" ON "session" ("user_id");

CREATE TABLE IF NOT EXISTS "account" (
  "id" text PRIMARY KEY NOT NULL,
  "account_id" text NOT NULL,
  "provider_id" text NOT NULL,
  "user_id" text NOT NULL REFERENCES "user"("id") ON DELETE CASCADE,
  "access_token" text,
  "refresh_token" text,
  "id_token" text,
  "access_token_expires_at" timestamp,
  "refresh_token_expires_at" timestamp,
  "scope" text,
  "password" text,
  "created_at" timestamp NOT NULL DEFAULT now(),
  "updated_at" timestamp NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS "account_user_id_idx" ON "account" ("user_id");

CREATE TABLE IF NOT EXISTS "verification" (
  "id" text PRIMARY KEY NOT NULL,
  "identifier" text NOT NULL,
  "value" text NOT NULL,
  "expires_at" timestamp NOT NULL,
  "created_at" timestamp DEFAULT now(),
  "updated_at" timestamp DEFAULT now()
);

CREATE TABLE IF NOT EXISTS "invite_codes" (
  "id" text PRIMARY KEY NOT NULL,
  "code" text NOT NULL UNIQUE,
  "label" text NOT NULL DEFAULT '',
  "max_uses" integer NOT NULL DEFAULT 1,
  "used_count" integer NOT NULL DEFAULT 0,
  "active" boolean NOT NULL DEFAULT true,
  "expires_at" timestamp,
  "created_by" text REFERENCES "user"("id") ON DELETE SET NULL,
  "created_at" timestamp NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS "pair_tokens" (
  "id" text PRIMARY KEY NOT NULL,
  "user_id" text NOT NULL REFERENCES "user"("id") ON DELETE CASCADE,
  "code_hash" text NOT NULL UNIQUE,
  "expires_at" timestamp NOT NULL,
  "consumed_at" timestamp,
  "created_by" text REFERENCES "user"("id") ON DELETE SET NULL,
  "created_at" timestamp NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS "pair_tokens_user_id_idx" ON "pair_tokens" ("user_id");

CREATE TABLE IF NOT EXISTS "cloud_ai_profiles" (
  "id" text PRIMARY KEY NOT NULL,
  "name" text NOT NULL,
  "protocol" text NOT NULL,
  "base_url" text NOT NULL,
  "default_model" text NOT NULL,
  "audio_mode" text NOT NULL DEFAULT 'openai_input_audio',
  "stt_model" text,
  "capabilities" jsonb NOT NULL,
  "extra_headers" jsonb NOT NULL DEFAULT '{}'::jsonb,
  "encrypted_api_key" text NOT NULL,
  "api_key_hint" text NOT NULL DEFAULT '••••••••',
  "note" text NOT NULL DEFAULT '',
  "enabled" boolean NOT NULL DEFAULT true,
  "config_version" integer NOT NULL DEFAULT 1,
  "created_at" timestamp NOT NULL DEFAULT now(),
  "updated_at" timestamp NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS "user_ai_assignments" (
  "id" text PRIMARY KEY NOT NULL,
  "user_id" text NOT NULL REFERENCES "user"("id") ON DELETE CASCADE,
  "profile_id" text NOT NULL REFERENCES "cloud_ai_profiles"("id") ON DELETE CASCADE,
  "is_default" boolean NOT NULL DEFAULT false,
  "active" boolean NOT NULL DEFAULT true,
  "created_at" timestamp NOT NULL DEFAULT now(),
  "updated_at" timestamp NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS "user_ai_assignment_unique_idx" ON "user_ai_assignments" ("user_id", "profile_id");
CREATE INDEX IF NOT EXISTS "user_ai_assignment_user_idx" ON "user_ai_assignments" ("user_id");

CREATE TABLE IF NOT EXISTS "storage_settings" (
  "id" text PRIMARY KEY NOT NULL,
  "enabled" boolean NOT NULL DEFAULT false,
  "endpoint" text NOT NULL DEFAULT '',
  "region" text NOT NULL DEFAULT 'auto',
  "bucket" text NOT NULL DEFAULT '',
  "access_key_id" text NOT NULL DEFAULT '',
  "encrypted_secret_access_key" text NOT NULL DEFAULT '',
  "secret_key_hint" text NOT NULL DEFAULT '',
  "public_base_url" text NOT NULL DEFAULT '',
  "force_path_style" boolean NOT NULL DEFAULT true,
  "per_user_quota_mb" integer NOT NULL DEFAULT 200,
  "apk_retention_count" integer NOT NULL DEFAULT 3,
  "updated_at" timestamp NOT NULL DEFAULT now()
);
ALTER TABLE "storage_settings" ADD COLUMN IF NOT EXISTS "apk_retention_count" integer NOT NULL DEFAULT 3;

CREATE TABLE IF NOT EXISTS "storage_objects" (
  "id" text PRIMARY KEY NOT NULL,
  "owner_user_id" text REFERENCES "user"("id") ON DELETE SET NULL,
  "kind" text NOT NULL,
  "provider" text NOT NULL,
  "storage_key" text NOT NULL UNIQUE,
  "file_name" text NOT NULL,
  "mime_type" text NOT NULL,
  "size_bytes" bigint NOT NULL,
  "sha256" text NOT NULL DEFAULT '',
  "ref_id" text,
  "created_at" timestamp NOT NULL DEFAULT now(),
  "deleted_at" timestamp
);
CREATE INDEX IF NOT EXISTS "storage_objects_owner_idx" ON "storage_objects" ("owner_user_id");
CREATE INDEX IF NOT EXISTS "storage_objects_kind_idx" ON "storage_objects" ("kind");

CREATE TABLE IF NOT EXISTS "app_releases" (
  "id" text PRIMARY KEY NOT NULL,
  "channel" text NOT NULL DEFAULT 'stable',
  "version_name" text NOT NULL,
  "version_code" integer NOT NULL UNIQUE,
  "git_sha" text NOT NULL DEFAULT '',
  "title" text NOT NULL DEFAULT '',
  "changelog" text NOT NULL DEFAULT '',
  "storage_object_id" text REFERENCES "storage_objects"("id") ON DELETE SET NULL,
  "storage_provider" text NOT NULL DEFAULT 'local',
  "storage_key" text NOT NULL,
  "file_name" text NOT NULL,
  "size_bytes" bigint NOT NULL,
  "sha256" text NOT NULL,
  "apk_available" boolean NOT NULL DEFAULT true,
  "source_tag" text NOT NULL DEFAULT '',
  "force_update" boolean NOT NULL DEFAULT false,
  "published" boolean NOT NULL DEFAULT true,
  "published_at" timestamp NOT NULL DEFAULT now(),
  "created_at" timestamp NOT NULL DEFAULT now(),
  "updated_at" timestamp NOT NULL DEFAULT now()
);
ALTER TABLE "app_releases" ADD COLUMN IF NOT EXISTS "apk_available" boolean NOT NULL DEFAULT true;
ALTER TABLE "app_releases" ADD COLUMN IF NOT EXISTS "source_tag" text NOT NULL DEFAULT '';
CREATE INDEX IF NOT EXISTS "app_releases_channel_pub_idx" ON "app_releases" ("channel", "published");

CREATE TABLE IF NOT EXISTS "github_sync_settings" (
  "id" text PRIMARY KEY NOT NULL,
  "enabled" boolean NOT NULL DEFAULT false,
  "repo_slug" text NOT NULL DEFAULT '',
  "encrypted_token" text NOT NULL DEFAULT '',
  "token_hint" text NOT NULL DEFAULT '',
  "auto_sync_interval_min" integer NOT NULL DEFAULT 10,
  "last_synced_at" timestamp,
  "last_sync_status" text NOT NULL DEFAULT 'idle',
  "last_sync_message" text NOT NULL DEFAULT '',
  "updated_at" timestamp NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS "bug_reports" (
  "id" text PRIMARY KEY NOT NULL,
  "user_id" text REFERENCES "user"("id") ON DELETE SET NULL,
  "reporter_name" text NOT NULL DEFAULT '',
  "category" text NOT NULL,
  "description" text NOT NULL,
  "status" text NOT NULL DEFAULT 'open',
  "app_version" text NOT NULL DEFAULT '',
  "version_code" integer NOT NULL DEFAULT 0,
  "git_sha" text NOT NULL DEFAULT '',
  "device_info" text NOT NULL DEFAULT '',
  "current_route" text NOT NULL DEFAULT '',
  "crash_report" text NOT NULL DEFAULT '',
  "recent_request_logs" jsonb NOT NULL DEFAULT '[]'::jsonb,
  "screenshot_object_ids" jsonb NOT NULL DEFAULT '[]'::jsonb,
  "admin_note" text NOT NULL DEFAULT '',
  "created_at" timestamp NOT NULL DEFAULT now(),
  "updated_at" timestamp NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS "bug_reports_status_idx" ON "bug_reports" ("status");
CREATE INDEX IF NOT EXISTS "bug_reports_created_idx" ON "bug_reports" ("created_at");

CREATE TABLE IF NOT EXISTS "user_backups" (
  "id" text PRIMARY KEY NOT NULL,
  "user_id" text NOT NULL REFERENCES "user"("id") ON DELETE CASCADE,
  "client_record_id" text NOT NULL,
  "tool_type" text NOT NULL,
  "title" text NOT NULL,
  "summary" text NOT NULL DEFAULT '',
  "payload_json" text NOT NULL,
  "attachment_object_ids" jsonb NOT NULL DEFAULT '[]'::jsonb,
  "total_bytes" bigint NOT NULL DEFAULT 0,
  "created_at" timestamp NOT NULL DEFAULT now(),
  "updated_at" timestamp NOT NULL DEFAULT now(),
  "deleted_at" timestamp
);
CREATE UNIQUE INDEX IF NOT EXISTS "user_backups_user_record_idx" ON "user_backups" ("user_id", "client_record_id");
CREATE INDEX IF NOT EXISTS "user_backups_user_idx" ON "user_backups" ("user_id");

CREATE TABLE IF NOT EXISTS "ai_usage_events" (
  "id" text PRIMARY KEY NOT NULL,
  "user_id" text NOT NULL REFERENCES "user"("id") ON DELETE CASCADE,
  "cloud_profile_id" text REFERENCES "cloud_ai_profiles"("id") ON DELETE SET NULL,
  "profile_name" text NOT NULL DEFAULT '',
  "protocol" text NOT NULL DEFAULT 'openai_compatible',
  "model" text NOT NULL DEFAULT '',
  "operation" text NOT NULL DEFAULT 'chat_stream',
  "scene" text NOT NULL DEFAULT 'other',
  "success" boolean NOT NULL DEFAULT true,
  "http_status" integer,
  "latency_ms" integer NOT NULL DEFAULT 0,
  "input_tokens" integer NOT NULL DEFAULT 0,
  "output_tokens" integer NOT NULL DEFAULT 0,
  "estimated_cost_micro_usd" bigint NOT NULL DEFAULT 0,
  "occurred_at" timestamp NOT NULL,
  "created_at" timestamp NOT NULL DEFAULT now()
);
ALTER TABLE "ai_usage_events" ALTER COLUMN "estimated_cost_micro_usd" TYPE bigint;
CREATE INDEX IF NOT EXISTS "ai_usage_events_user_occurred_idx" ON "ai_usage_events" ("user_id", "occurred_at");
CREATE INDEX IF NOT EXISTS "ai_usage_events_profile_idx" ON "ai_usage_events" ("cloud_profile_id");
CREATE INDEX IF NOT EXISTS "ai_usage_events_occurred_idx" ON "ai_usage_events" ("occurred_at");

CREATE TABLE IF NOT EXISTS "cloud_map_profiles" (
  "id" text PRIMARY KEY NOT NULL,
  "name" text NOT NULL,
  "provider_type" text NOT NULL DEFAULT 'google_places_new',
  "field_tier" text NOT NULL DEFAULT 'pro',
  "fallback_to_osm" boolean NOT NULL DEFAULT true,
  "encrypted_api_key" text NOT NULL,
  "api_key_hint" text NOT NULL DEFAULT '••••••••',
  "note" text NOT NULL DEFAULT '',
  "enabled" boolean NOT NULL DEFAULT true,
  "config_version" integer NOT NULL DEFAULT 1,
  "created_at" timestamp NOT NULL DEFAULT now(),
  "updated_at" timestamp NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS "user_map_assignments" (
  "id" text PRIMARY KEY NOT NULL,
  "user_id" text NOT NULL REFERENCES "user"("id") ON DELETE CASCADE,
  "profile_id" text NOT NULL REFERENCES "cloud_map_profiles"("id") ON DELETE CASCADE,
  "is_default" boolean NOT NULL DEFAULT false,
  "active" boolean NOT NULL DEFAULT true,
  "created_at" timestamp NOT NULL DEFAULT now(),
  "updated_at" timestamp NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS "user_map_assignment_unique_idx" ON "user_map_assignments" ("user_id", "profile_id");
CREATE INDEX IF NOT EXISTS "user_map_assignment_user_idx" ON "user_map_assignments" ("user_id");

CREATE TABLE IF NOT EXISTS "map_usage_events" (
  "id" text PRIMARY KEY NOT NULL,
  "user_id" text NOT NULL REFERENCES "user"("id") ON DELETE CASCADE,
  "cloud_profile_id" text REFERENCES "cloud_map_profiles"("id") ON DELETE SET NULL,
  "sku_tier" text NOT NULL DEFAULT 'pro',
  "scene" text NOT NULL DEFAULT 'other',
  "success" boolean NOT NULL DEFAULT true,
  "http_status" integer,
  "latency_ms" integer NOT NULL DEFAULT 0,
  "occurred_at" timestamp NOT NULL,
  "created_at" timestamp NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS "map_usage_events_user_occurred_idx" ON "map_usage_events" ("user_id", "occurred_at");
CREATE INDEX IF NOT EXISTS "map_usage_events_profile_idx" ON "map_usage_events" ("cloud_profile_id");

CREATE TABLE IF NOT EXISTS "cloud_web_search_profiles" (
  "id" text PRIMARY KEY NOT NULL,
  "name" text NOT NULL,
  "provider_type" text NOT NULL DEFAULT 'brave',
  "result_count" integer NOT NULL DEFAULT 5,
  "encrypted_api_key" text NOT NULL,
  "api_key_hint" text NOT NULL DEFAULT '••••••••',
  "note" text NOT NULL DEFAULT '',
  "enabled" boolean NOT NULL DEFAULT true,
  "config_version" integer NOT NULL DEFAULT 1,
  "created_at" timestamp NOT NULL DEFAULT now(),
  "updated_at" timestamp NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS "user_web_search_assignments" (
  "id" text PRIMARY KEY NOT NULL,
  "user_id" text NOT NULL REFERENCES "user"("id") ON DELETE CASCADE,
  "profile_id" text NOT NULL REFERENCES "cloud_web_search_profiles"("id") ON DELETE CASCADE,
  "is_default" boolean NOT NULL DEFAULT false,
  "active" boolean NOT NULL DEFAULT true,
  "created_at" timestamp NOT NULL DEFAULT now(),
  "updated_at" timestamp NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS "user_web_search_assignment_unique_idx" ON "user_web_search_assignments" ("user_id", "profile_id");
CREATE INDEX IF NOT EXISTS "user_web_search_assignment_user_idx" ON "user_web_search_assignments" ("user_id");

CREATE TABLE IF NOT EXISTS "app_release_deltas" (
  "id" text PRIMARY KEY NOT NULL,
  "release_id" text NOT NULL REFERENCES "app_releases"("id") ON DELETE CASCADE,
  "storage_object_id" text REFERENCES "storage_objects"("id") ON DELETE SET NULL,
  "storage_provider" text NOT NULL DEFAULT 'local',
  "storage_key" text NOT NULL,
  "file_name" text NOT NULL,
  "size_bytes" bigint NOT NULL,
  "sha256" text NOT NULL DEFAULT '',
  "created_at" timestamp NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS "app_release_deltas_release_idx" ON "app_release_deltas" ("release_id");

CREATE TABLE IF NOT EXISTS "encrypted_sync_items" (
  "server_seq" bigserial PRIMARY KEY NOT NULL,
  "user_id" text NOT NULL REFERENCES "user"("id") ON DELETE CASCADE,
  "entity_id" text NOT NULL,
  "entity_type" text NOT NULL,
  "key_version" integer NOT NULL DEFAULT 1,
  "iv_base64" text NOT NULL,
  "ciphertext_base64" text NOT NULL,
  "ciphertext_sha256" text NOT NULL,
  "updated_at" timestamp NOT NULL,
  "deleted_at" timestamp,
  "created_at" timestamp NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS "encrypted_sync_items_user_entity_uidx" ON "encrypted_sync_items" ("user_id", "entity_type", "entity_id");
CREATE INDEX IF NOT EXISTS "encrypted_sync_items_user_seq_idx" ON "encrypted_sync_items" ("user_id", "server_seq");

CREATE TABLE IF NOT EXISTS "encrypted_sync_blobs" (
  "id" text PRIMARY KEY NOT NULL,
  "user_id" text NOT NULL REFERENCES "user"("id") ON DELETE CASCADE,
  "storage_object_id" text REFERENCES "storage_objects"("id") ON DELETE SET NULL,
  "key_version" integer NOT NULL DEFAULT 1,
  "iv_base64" text NOT NULL,
  "ciphertext_sha256" text NOT NULL,
  "size_bytes" bigint NOT NULL,
  "created_at" timestamp NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS "encrypted_sync_blobs_user_idx" ON "encrypted_sync_blobs" ("user_id");

CREATE TABLE IF NOT EXISTS "sync_key_handoffs" (
  "code" text PRIMARY KEY NOT NULL,
  "user_id" text NOT NULL REFERENCES "user"("id") ON DELETE CASCADE,
  "sender_public_key_x963_base64" text NOT NULL,
  "iv_base64" text NOT NULL,
  "ciphertext_base64" text NOT NULL,
  "expires_at" timestamp NOT NULL,
  "consumed_at" timestamp,
  "created_at" timestamp NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS "sync_key_handoffs_user_idx" ON "sync_key_handoffs" ("user_id");
`;

/**
 * 幂等初始化 PostgreSQL 表结构（每次进程生命周期仅执行一次）。
 */
export function ensureDatabaseSchema(): Promise<void> {
  if (!globalForDb.__yorozuyaSchemaReady) {
    globalForDb.__yorozuyaSchemaReady = getPool()
      .query(INIT_SQL)
      .then(() => undefined)
      .catch((err) => {
        globalForDb.__yorozuyaSchemaReady = undefined;
        throw err;
      });
  }
  return globalForDb.__yorozuyaSchemaReady;
}
