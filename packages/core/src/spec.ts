import rawPresets from "../../spec/presets/prompts.json";

export type ToolKind = "vision" | "audio" | "ask" | "lens" | "f2f" | "pocket" | "vault";

export interface PromptPreset {
  id: string;
  title: string;
  subtitle: string;
  category: string;
  supportedTools: string[];
  iconKey: string;
  systemPrompt: string;
  userPromptTemplate: string;
  outputContract: {
    format: string;
    firstHeading: string;
  };
  sortOrder: number;
  isBuiltin: boolean;
  version: number;
}

export type ProviderProtocol = "gemini_native" | "openai_compatible";

export interface ProviderProfile {
  id: string;
  name: string;
  protocol: ProviderProtocol;
  baseUrl: string;
  defaultModel: string;
  apiKey?: string;
  cloudProfileId?: string;
  usePortalProxy?: boolean;
  isDefault?: boolean;
  updatedAt: string;
}

export interface ChatTurn {
  id: string;
  role: "user" | "assistant";
  content: string;
  createdAt: string;
  model?: string;
}

export interface MediaAttachment {
  id: string;
  mimeType: string;
  fileName: string;
  sizeBytes: number;
  sha256: string;
  blobId?: string;
  localDataUrl?: string;
  durationMs?: number;
}

export interface AudioMark {
  id: string;
  offsetMs: number;
  label: string;
  createdAt: string;
}

export interface RecordItem {
  id: string;
  toolType: ToolKind;
  title: string;
  summary: string;
  presetId?: string;
  sourceText?: string;
  markdownResult: string;
  turns: ChatTurn[];
  attachments: MediaAttachment[];
  marks?: AudioMark[];
  tags: string[];
  pinned?: boolean;
  createdAt: string;
  updatedAt: string;
  deletedAt: string | null;
}

export type VaultCardKind =
  | "address_card"
  | "residence_card"
  | "health_insurance"
  | "my_number"
  | "passport"
  | "bank_card"
  | "important_doc";

export interface VaultField {
  key: string;
  label: string;
  value: string;
  sensitive?: boolean;
}

export interface VaultItem {
  id: string;
  kind: VaultCardKind;
  title: string;
  subtitle: string;
  skinColor?: string;
  fields: VaultField[];
  attachments: MediaAttachment[];
  notes: string;
  createdAt: string;
  updatedAt: string;
  deletedAt: string | null;
}

export interface PocketConfigRecord {
  id: string;
  kind: "address_profile" | "custom_card" | "custom_prompt" | "preferences";
  title: string;
  payload: Record<string, unknown>;
  updatedAt: string;
  deletedAt: string | null;
}

export type SyncEntityType = "record" | "vault_item" | "pocket_config";

export interface EncryptedSyncEnvelope {
  id: string;
  entityType: SyncEntityType;
  keyVersion: number;
  ivBase64: string;
  ciphertextBase64: string;
  ciphertextSha256: string;
  updatedAt: string;
  deletedAt: string | null;
  serverSeq?: string;
}

const builtinPresets: PromptPreset[] = (rawPresets.presets as PromptPreset[])
  .slice()
  .sort((a, b) => a.sortOrder - b.sortOrder);

export function getBuiltinPresets(tool?: string): PromptPreset[] {
  if (!tool) return builtinPresets;
  return builtinPresets.filter((p) => p.supportedTools.includes(tool));
}

export function getPresetById(id: string): PromptPreset | undefined {
  return builtinPresets.find((p) => p.id === id);
}

/**
 * Generates an RFC 9562 UUIDv7 string using WebCrypto randomness.
 */
export function generateUuidV7(nowMs: number = Date.now()): string {
  const bytes = new Uint8Array(16);
  crypto.getRandomValues(bytes);

  const ts = BigInt(nowMs);
  bytes[0] = Number((ts >> 40n) & 0xffn);
  bytes[1] = Number((ts >> 32n) & 0xffn);
  bytes[2] = Number((ts >> 24n) & 0xffn);
  bytes[3] = Number((ts >> 16n) & 0xffn);
  bytes[4] = Number((ts >> 8n) & 0xffn);
  bytes[5] = Number(ts & 0xffn);

  bytes[6] = (bytes[6] & 0x0f) | 0x70;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;

  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}
