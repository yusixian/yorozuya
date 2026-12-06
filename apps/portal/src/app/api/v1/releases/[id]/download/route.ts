import { Readable } from "node:stream";
import { eq } from "drizzle-orm";
import { NextResponse } from "next/server";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { appReleases } from "@/lib/db/schema";
import { parseHttpRange } from "@/lib/format";
import {
  createLocalObjectStream,
  createPresignedDownloadUrl,
  resolvePublicObjectUrl,
  statLocalObject,
} from "@/lib/storage";

export const dynamic = "force-dynamic";

export async function GET(
  request: Request,
  context: { params: Promise<{ id: string }> },
) {
  await ensureDatabaseSchema();
  const { id } = await context.params;

  const rows = await db
    .select()
    .from(appReleases)
    .where(eq(appReleases.id, id))
    .limit(1);
  const rel = rows[0];
  if (!rel || !rel.published || !rel.apkAvailable) {
    return NextResponse.json({ error: "该版本安装包已滚动归档，请下载最新稳定版" }, { status: 404 });
  }

  // S3 / R2 优先走公开 CDN 直链或短期签名直链（Cloudflare R2 原生支持 Range 断点续传）
  if (rel.storageProvider === "s3") {
    const publicUrl = await resolvePublicObjectUrl(rel.storageKey);
    if (publicUrl) {
      return NextResponse.redirect(publicUrl, { status: 302 });
    }
    const signedUrl = await createPresignedDownloadUrl({
      storageKey: rel.storageKey,
      downloadFileName: rel.fileName,
      expiresSec: 1800,
    });
    if (signedUrl) {
      return NextResponse.redirect(signedUrl, { status: 302 });
    }
  }

  // 本地持久化目录兜底：完整支持 HTTP Range (206 Partial Content) 断点续传
  const stats = await statLocalObject(rel.storageKey);
  if (!stats || !stats.isFile()) {
    return NextResponse.json({ error: "安装包文件不存在" }, { status: 404 });
  }

  const totalSize = stats.size;
  const rangeHeader = request.headers.get("range");
  const parsedRange = parseHttpRange(rangeHeader, totalSize);

  const baseHeaders: Record<string, string> = {
    "Content-Type": "application/vnd.android.package-archive",
    "Content-Disposition": `attachment; filename="${rel.fileName.replace(/"/g, "")}"`,
    "Accept-Ranges": "bytes",
    "Cache-Control": "public, max-age=3600",
    "X-Checksum-SHA256": rel.sha256,
  };

  if (parsedRange === "invalid") {
    return new NextResponse(null, {
      status: 416,
      headers: {
        ...baseHeaders,
        "Content-Range": `bytes */${totalSize}`,
      },
    });
  }

  if (parsedRange) {
    const { start, end } = parsedRange;
    const chunkSize = end - start + 1;
    const nodeStream = createLocalObjectStream(rel.storageKey, start, end);
    const webStream = Readable.toWeb(nodeStream) as ReadableStream;
    return new NextResponse(webStream, {
      status: 206,
      headers: {
        ...baseHeaders,
        "Content-Range": `bytes ${start}-${end}/${totalSize}`,
        "Content-Length": String(chunkSize),
      },
    });
  }

  const nodeStream = createLocalObjectStream(rel.storageKey);
  const webStream = Readable.toWeb(nodeStream) as ReadableStream;
  return new NextResponse(webStream, {
    status: 200,
    headers: {
      ...baseHeaders,
      "Content-Length": String(totalSize),
    },
  });
}
