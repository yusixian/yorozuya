import { getSessionFromHeaders } from "@/lib/auth";
import { generateUuidV7 } from "@/lib/crypto";
import { sanitizeFileName } from "@/lib/format";
import { handleApiRoute, jsonError, jsonOk } from "@/lib/http";
import { saveStoredObject } from "@/lib/storage";

const MAX_SCREENSHOT_BYTES = 6 * 1024 * 1024; // 单张截图上限 6MB
const ALLOWED_IMAGE_MIMES = new Set(["image/jpeg", "image/png", "image/webp"]);

export async function POST(request: Request) {
  return handleApiRoute(async () => {
    const sessionCtx = await getSessionFromHeaders(request.headers);
    const form = await request.formData();
    const file = form.get("file");
    if (!(file instanceof File)) {
      return jsonError("请上传截图文件（字段名 file）", 400);
    }

    const mime = file.type || "image/jpeg";
    if (!ALLOWED_IMAGE_MIMES.has(mime)) {
      return jsonError("仅支持 JPG / PNG / WebP 截图格式", 400);
    }

    const buffer = Buffer.from(await file.arrayBuffer());
    if (buffer.length === 0 || buffer.length > MAX_SCREENSHOT_BYTES) {
      return jsonError("截图大小需在 1B ~ 6MB 之间", 400);
    }

    const ext = mime === "image/png" ? "png" : mime === "image/webp" ? "webp" : "jpg";
    const ownerSegment = sessionCtx?.user.id || "anonymous";
    const objUid = generateUuidV7();
    const safeName = sanitizeFileName(file.name, `screenshot.${ext}`);
    const storageKey = `bug-screenshots/${ownerSegment}/${objUid}.${ext}`;

    const stored = await saveStoredObject({
      ownerUserId: sessionCtx?.user.id ?? null,
      kind: "bug_screenshot",
      storageKey,
      fileName: safeName,
      mimeType: mime,
      buffer,
    });

    return jsonOk(
      {
        objectId: stored.id,
        sizeBytes: Number(stored.sizeBytes),
        sha256: stored.sha256,
      },
      201,
    );
  });
}
