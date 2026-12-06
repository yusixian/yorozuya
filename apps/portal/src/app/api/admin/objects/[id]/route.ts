import { Readable } from "node:stream";
import { eq } from "drizzle-orm";
import { NextResponse } from "next/server";
import { requireAdminSession } from "@/lib/auth";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { storageObjects } from "@/lib/db/schema";
import { handleApiRoute, jsonError } from "@/lib/http";
import {
  createLocalObjectStream,
  createPresignedDownloadUrl,
  statLocalObject,
} from "@/lib/storage";

export const dynamic = "force-dynamic";

export async function GET(
  request: Request,
  context: { params: Promise<{ id: string }> },
) {
  return handleApiRoute(async () => {
    await requireAdminSession(request.headers);
    await ensureDatabaseSchema();
    const { id } = await context.params;

    const rows = await db
      .select()
      .from(storageObjects)
      .where(eq(storageObjects.id, id))
      .limit(1);
    const obj = rows[0];
    if (!obj || obj.deletedAt) {
      return jsonError("对象不存在", 404);
    }

    if (obj.provider === "s3") {
      const signed = await createPresignedDownloadUrl({
        storageKey: obj.storageKey,
        expiresSec: 600,
      });
      if (signed) {
        return NextResponse.redirect(signed, { status: 302 });
      }
    }

    const stats = await statLocalObject(obj.storageKey);
    if (!stats || !stats.isFile()) {
      return jsonError("本地文件不存在", 404);
    }
    const stream = Readable.toWeb(createLocalObjectStream(obj.storageKey)) as ReadableStream;
    return new NextResponse(stream, {
      status: 200,
      headers: {
        "Content-Type": obj.mimeType,
        "Content-Length": String(stats.size),
        "Cache-Control": "private, max-age=300",
      },
    });
  });
}
