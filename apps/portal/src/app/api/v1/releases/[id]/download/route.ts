import { Readable } from "node:stream";
import { and, eq } from "drizzle-orm";
import { NextResponse } from "next/server";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { appReleaseDeltas, appReleases } from "@/lib/db/schema";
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

  const { searchParams } = new URL(request.url);
  const deltaId = searchParams.get("deltaId")?.trim();
  let targetProvider = rel.storageProvider;
  let targetKey = rel.storageKey;
  let targetFileName = rel.fileName;
  let targetSha256 = rel.sha256;
  let targetContentType = "application/vnd.android.package-archive";

  if (deltaId) {
    const deltaRows = await db
      .select()
      .from(appReleaseDeltas)
      .where(and(eq(appReleaseDeltas.id, deltaId), eq(appReleaseDeltas.releaseId, rel.id)))
      .limit(1);
    const delta = deltaRows[0];
    if (!delta) {
      return NextResponse.json({ error: "请求的增量补丁不存在或已清理" }, { status: 404 });
    }
    targetProvider = delta.storageProvider;
    targetKey = delta.storageKey;
    targetFileName = delta.fileName;
    targetSha256 = delta.sha256;
    targetContentType = "application/octet-stream";
  }

  // S3 / R2 优先走公开 CDN 直链或短期签名直链（Cloudflare R2 原生支持 Range 断点续传）
  if (targetProvider === "s3") {
    const publicUrl = await resolvePublicObjectUrl(targetKey);
    if (publicUrl) {
      return NextResponse.redirect(publicUrl, { status: 302 });
    }
    const signedUrl = await createPresignedDownloadUrl({
      storageKey: targetKey,
      downloadFileName: targetFileName,
      expiresSec: 1800,
    });
    if (signedUrl) {
      return NextResponse.redirect(signedUrl, { status: 302 });
    }
  }

  // 本地持久化目录兜底：完整支持 HTTP Range (206 Partial Content) 断点续传
  const stats = await statLocalObject(targetKey);
  if (!stats || !stats.isFile()) {
    return NextResponse.json({ error: "安装包或补丁文件不存在" }, { status: 404 });
  }

  const totalSize = stats.size;
  const rangeHeader = request.headers.get("range");
  const parsedRange = parseHttpRange(rangeHeader, totalSize);

  const baseHeaders: Record<string, string> = {
    "Content-Type": targetContentType,
    "Content-Disposition": `attachment; filename="${targetFileName.replace(/"/g, "")}"`,
    "Accept-Ranges": "bytes",
    "Cache-Control": "public, max-age=3600",
    "X-Checksum-SHA256": targetSha256,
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
    const nodeStream = createLocalObjectStream(targetKey, start, end);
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

  const nodeStream = createLocalObjectStream(targetKey);
  const webStream = Readable.toWeb(nodeStream) as ReadableStream;
  return new NextResponse(webStream, {
    status: 200,
    headers: {
      ...baseHeaders,
      "Content-Length": String(totalSize),
    },
  });
}
