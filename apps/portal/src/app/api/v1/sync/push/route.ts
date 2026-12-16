import { and, eq, sql } from "drizzle-orm";
import { z } from "zod";
import { requireUserSession } from "@/lib/auth";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { encryptedSyncItems } from "@/lib/db/schema";
import { handleApiRoute, jsonOk } from "@/lib/http";

export const dynamic = "force-dynamic";

const envelopeSchema = z.object({
  id: z.string().trim().min(1).max(128),
  entityType: z.enum(["record", "vault_item", "pocket_config"]),
  keyVersion: z.number().int().min(1).max(100).default(1),
  ivBase64: z.string().trim().min(8).max(64),
  ciphertextBase64: z.string().min(16).max(2 * 1024 * 1024),
  ciphertextSha256: z.string().regex(/^[0-9a-f]{64}$/i),
  updatedAt: z.string().datetime(),
  deletedAt: z.string().datetime().nullable().optional().default(null),
});

const pushPayloadSchema = z.object({
  items: z.array(envelopeSchema).min(1).max(200),
});

export async function POST(request: Request) {
  return handleApiRoute(async () => {
    const ctx = await requireUserSession(request.headers);
    await ensureDatabaseSchema();

    const body = pushPayloadSchema.parse(await request.json());
    let accepted = 0;
    let maxSeq = 0n;
    const conflicts: string[] = [];

    for (const item of body.items) {
      const incomingUpdatedAt = new Date(item.updatedAt);
      const incomingDeletedAt = item.deletedAt ? new Date(item.deletedAt) : null;

      const existing = await db
        .select({
          serverSeq: encryptedSyncItems.serverSeq,
          updatedAt: encryptedSyncItems.updatedAt,
        })
        .from(encryptedSyncItems)
        .where(
          and(
            eq(encryptedSyncItems.userId, ctx.user.id),
            eq(encryptedSyncItems.entityType, item.entityType),
            eq(encryptedSyncItems.entityId, item.id),
          ),
        )
        .limit(1);

      if (existing[0] && existing[0].updatedAt.getTime() > incomingUpdatedAt.getTime()) {
        conflicts.push(item.id);
        if (existing[0].serverSeq > maxSeq) {
          maxSeq = existing[0].serverSeq;
        }
        continue;
      }

      if (existing[0]) {
        // Delete & re-insert or advance server_seq monotonically so pull cursors see the update.
        const [updated] = await db
          .update(encryptedSyncItems)
          .set({
            serverSeq: sql`nextval(pg_get_serial_sequence('encrypted_sync_items', 'server_seq'))`,
            keyVersion: item.keyVersion,
            ivBase64: item.ivBase64,
            ciphertextBase64: item.ciphertextBase64,
            ciphertextSha256: item.ciphertextSha256.toLowerCase(),
            updatedAt: incomingUpdatedAt,
            deletedAt: incomingDeletedAt,
          })
          .where(
            and(
              eq(encryptedSyncItems.userId, ctx.user.id),
              eq(encryptedSyncItems.entityType, item.entityType),
              eq(encryptedSyncItems.entityId, item.id),
            ),
          )
          .returning({ serverSeq: encryptedSyncItems.serverSeq });

        if (updated && updated.serverSeq > maxSeq) {
          maxSeq = updated.serverSeq;
        }
      } else {
        const [inserted] = await db
          .insert(encryptedSyncItems)
          .values({
            userId: ctx.user.id,
            entityId: item.id,
            entityType: item.entityType,
            keyVersion: item.keyVersion,
            ivBase64: item.ivBase64,
            ciphertextBase64: item.ciphertextBase64,
            ciphertextSha256: item.ciphertextSha256.toLowerCase(),
            updatedAt: incomingUpdatedAt,
            deletedAt: incomingDeletedAt,
          })
          .returning({ serverSeq: encryptedSyncItems.serverSeq });

        if (inserted && inserted.serverSeq > maxSeq) {
          maxSeq = inserted.serverSeq;
        }
      }

      accepted += 1;
    }

    return jsonOk({
      accepted,
      serverCursor: maxSeq.toString(),
      conflicts,
    });
  });
}
