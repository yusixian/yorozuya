import {
  decryptSyncEntity,
  encryptSyncEntity,
  generateHandoffKeyPair,
  unwrapSmkFromHandoff,
  wrapSmkForHandoff,
} from "./crypto";
import type { EncryptedSyncEnvelope, SyncEntityType } from "./spec";

export interface SyncClientConfig {
  portalBaseUrl: string;
  userId: string;
  smk: Uint8Array;
  bearerToken?: string;
}

export interface PullSyncResponse {
  nextCursor: string;
  hasMore: boolean;
  items: EncryptedSyncEnvelope[];
}

export interface PushSyncResponse {
  accepted: number;
  serverCursor: string;
  conflicts: string[];
}

export interface DecryptedSyncItem<T = unknown> {
  envelope: EncryptedSyncEnvelope;
  payload: T;
}

export class E2eeSyncClient {
  private readonly baseUrl: string;
  private readonly userId: string;
  private readonly smk: Uint8Array;
  private readonly bearerToken?: string;

  constructor(config: SyncClientConfig) {
    this.baseUrl = config.portalBaseUrl.replace(/\/+$/, "");
    this.userId = config.userId;
    this.smk = config.smk;
    this.bearerToken = config.bearerToken;
  }

  private headers(): Record<string, string> {
    const h: Record<string, string> = { "Content-Type": "application/json" };
    if (this.bearerToken) {
      h.Authorization = `Bearer ${this.bearerToken}`;
    }
    return h;
  }

  async pullAndDecrypt(cursor = "0", limit = 200): Promise<{
    nextCursor: string;
    hasMore: boolean;
    items: DecryptedSyncItem[];
  }> {
    const url = `${this.baseUrl}/api/v1/sync/pull?cursor=${encodeURIComponent(cursor)}&limit=${limit}`;
    const res = await fetch(url, {
      method: "GET",
      headers: this.headers(),
      credentials: "include",
    });
    if (!res.ok) {
      throw new Error(`同步拉取失败 (${res.status})`);
    }
    const data = (await res.json()) as PullSyncResponse;
    const decrypted: DecryptedSyncItem[] = [];
    for (const envelope of data.items) {
      const payload = await decryptSyncEntity({
        smk: this.smk,
        userId: this.userId,
        envelope,
      });
      decrypted.push({ envelope, payload });
    }
    return {
      nextCursor: data.nextCursor,
      hasMore: data.hasMore,
      items: decrypted,
    };
  }

  async encryptAndPush(
    entries: Array<{
      id: string;
      entityType: SyncEntityType;
      payload: unknown;
      updatedAt: string;
      deletedAt: string | null;
    }>,
  ): Promise<PushSyncResponse> {
    const items: EncryptedSyncEnvelope[] = [];
    for (const entry of entries) {
      items.push(
        await encryptSyncEntity({
          smk: this.smk,
          userId: this.userId,
          entityType: entry.entityType,
          entityId: entry.id,
          payload: entry.payload,
          updatedAt: entry.updatedAt,
          deletedAt: entry.deletedAt,
        }),
      );
    }
    const res = await fetch(`${this.baseUrl}/api/v1/sync/push`, {
      method: "POST",
      headers: this.headers(),
      credentials: "include",
      body: JSON.stringify({ items }),
    });
    if (!res.ok) {
      throw new Error(`同步推送失败 (${res.status})`);
    }
    return (await res.json()) as PushSyncResponse;
  }

  async createKeyHandoffSession(handoffCode: string, receiverPublicKeyX963Base64: string): Promise<void> {
    const wrapped = await wrapSmkForHandoff({
      smk: this.smk,
      receiverPublicKeyX963Base64,
      handoffCode,
    });
    const res = await fetch(`${this.baseUrl}/api/v1/sync/key-handoff`, {
      method: "POST",
      headers: this.headers(),
      credentials: "include",
      body: JSON.stringify({
        code: handoffCode.trim().toUpperCase(),
        senderPublicKeyX963Base64: wrapped.senderPublicKeyX963Base64,
        ivBase64: wrapped.ivBase64,
        ciphertextBase64: wrapped.ciphertextBase64,
      }),
    });
    if (!res.ok) {
      throw new Error(`密钥配对中转上传失败 (${res.status})`);
    }
  }

  static async startReceiverHandoff(): Promise<{
    handoffCode: string;
    privateKey: CryptoKey;
    publicKeyX963Base64: string;
  }> {
    const kp = await generateHandoffKeyPair();
    const digits = new Uint32Array(1);
    crypto.getRandomValues(digits);
    const code = String((digits[0] % 900000) + 100000);
    return {
      handoffCode: code,
      privateKey: kp.privateKey,
      publicKeyX963Base64: kp.publicKeyX963Base64,
    };
  }

  static async claimKeyHandoff(params: {
    portalBaseUrl: string;
    bearerToken?: string;
    handoffCode: string;
    receiverPrivateKey: CryptoKey;
  }): Promise<Uint8Array> {
    const headers: Record<string, string> = {};
    if (params.bearerToken) {
      headers.Authorization = `Bearer ${params.bearerToken}`;
    }
    const base = params.portalBaseUrl.replace(/\/+$/, "");
    const res = await fetch(
      `${base}/api/v1/sync/key-handoff/${encodeURIComponent(params.handoffCode.trim().toUpperCase())}`,
      {
        method: "GET",
        headers,
        credentials: "include",
      },
    );
    if (!res.ok) {
      throw new Error(`获取配对密钥失败 (${res.status})`);
    }
    const payload = (await res.json()) as {
      senderPublicKeyX963Base64: string;
      ivBase64: string;
      ciphertextBase64: string;
    };
    return unwrapSmkFromHandoff({
      receiverPrivateKey: params.receiverPrivateKey,
      senderPublicKeyX963Base64: payload.senderPublicKeyX963Base64,
      handoffCode: params.handoffCode,
      ivBase64: payload.ivBase64,
      ciphertextBase64: payload.ciphertextBase64,
    });
  }
}
