import { and, eq } from "drizzle-orm";
import { NextResponse } from "next/server";
import { requireUserSession } from "@/lib/auth";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { encryptedSyncBlobs, storageObjects } from "@/lib/db/schema";
import { handleApiRoute, jsonError, jsonOk } from "@/lib/http";
import { createLocalObjectStream, createPresignedDownloadUrl } from "@/lib/storage";

export const dynamic = "force-dynamic";

export async function GET(
  request: Request,
  context: { params: Promise<{ id: string }> },
) {
  return handleApiRoute(async () => {
    const ctx = await requireUserSession(request.headers);
    await ensureDatabaseSchema();
    const { id } = await context.params;

    const rows = await db
      .select({
        blob: encryptedSyncBlobs,
        obj: storageObjects,
      })
      .from(encryptedSyncBlobs)
      .leftJoin(storageObjects, eq(encryptedSyncBlobs.storageObjectId, storageObjects.id))
      .where(and(eq(encryptedSyncBlobs.id, id), eq(encryptedSyncBlobs.userId, ctx.user.id)))
      .limit(1);

    const row = rows[0];
    if (!row || !row.obj) {
      return jsonError("未找到对应的密文附件", 404);
    }

    const url = new URL(request.url);
    const mode = url.searchParams.get("mode");

    if (row.obj.provider === "s3" && mode !== "raw") {
      const downloadUrl = await createPresignedDownloadUrl({
        storageKey: row.obj.storageKey,
        downloadFileName: row.obj.fileName,
        expiresSec: 300,
      });
      if (downloadUrl) {
        return jsonOk({
          blobId: row.blob.id,
          keyVersion: row.blob.keyVersion,
          ivBase64: row.blob.ivBase64,
          ciphertextSha256: row.blob.ciphertextSha256,
          sizeBytes: Number(row.blob.sizeBytes),
          downloadUrl,
        });
      }
    }

    const stream = createLocalObjectStream(row.obj.storageKey);
    const chunks: Buffer[] = [];
    for await (const chunk of stream) {
      chunks.push(Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk));
    }
    const body = Buffer.concat(chunks);

    if (mode === "raw") {
      return new NextResponse(body, {
        status: 200,
        headers: {
          "Content-Type": "application/octet-stream",
          "X-Yorozuya-Iv-Base64": row.blob.ivBase64,
          "X-Yorozuya-Ciphertext-Sha256": row.blob.ciphertextSha256,
          "X-Yorozuya-Key-Version": String(row.blob.keyVersion),
        },
      });
    }

    return jsonOk({
      blobId: row.blob.id,
      keyVersion: row.blob.keyVersion,
      ivBase64: row.blob.ivBase64,
      ciphertextSha256: row.blob.ciphertextSha256,
      sizeBytes: Number(row.blob.sizeBytes),
      ciphertextBase64: body.toString("base64"),
    });
  });
}
