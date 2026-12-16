import { z } from "zod";
import { requireUserSession } from "@/lib/auth";
import { generateUuidV7, sha256Hex } from "@/lib/crypto";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { encryptedSyncBlobs } from "@/lib/db/schema";
import { handleApiRoute, jsonError, jsonOk } from "@/lib/http";
import {
  getEffectiveStorageConfig,
  getUserStorageBytes,
  saveStoredObject,
} from "@/lib/storage";

export const dynamic = "force-dynamic";

const uploadBlobSchema = z.object({
  blobId: z.string().trim().min(1).max(128).optional(),
  keyVersion: z.number().int().min(1).max(100).default(1),
  ivBase64: z.string().trim().min(8).max(64),
  ciphertextBase64: z.string().min(16).max(20 * 1024 * 1024),
  ciphertextSha256: z.string().regex(/^[0-9a-f]{64}$/i),
});

export async function POST(request: Request) {
  return handleApiRoute(async () => {
    const ctx = await requireUserSession(request.headers);
    await ensureDatabaseSchema();

    const body = uploadBlobSchema.parse(await request.json());
    const buffer = Buffer.from(body.ciphertextBase64, "base64");
    const actualSha = sha256Hex(buffer);
    if (actualSha !== body.ciphertextSha256.toLowerCase()) {
      return jsonError("密文附件 SHA-256 校验失败", 400);
    }

    const [usedBytes, storageCfg] = await Promise.all([
      getUserStorageBytes(ctx.user.id),
      getEffectiveStorageConfig(),
    ]);
    const quotaBytes = storageCfg.perUserQuotaMb * 1024 * 1024;
    if (usedBytes + buffer.length > quotaBytes) {
      return jsonError("云端存储配额不足", 413);
    }

    const blobId = body.blobId || generateUuidV7();
    const stored = await saveStoredObject({
      ownerUserId: ctx.user.id,
      kind: "sync_blob",
      storageKey: `sync-blobs/${ctx.user.id}/${blobId}.bin`,
      fileName: `${blobId}.bin`,
      mimeType: "application/octet-stream",
      buffer,
      refId: blobId,
    });

    await db
      .insert(encryptedSyncBlobs)
      .values({
        id: blobId,
        userId: ctx.user.id,
        storageObjectId: stored.id,
        keyVersion: body.keyVersion,
        ivBase64: body.ivBase64,
        ciphertextSha256: actualSha,
        sizeBytes: buffer.length,
      })
      .onConflictDoNothing();

    return jsonOk({
      blobId,
      sizeBytes: buffer.length,
      ciphertextSha256: actualSha,
    });
  });
}
