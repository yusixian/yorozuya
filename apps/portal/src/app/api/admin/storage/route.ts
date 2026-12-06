import { z } from "zod";
import { requireAdminSession } from "@/lib/auth";
import { handleApiRoute, jsonOk } from "@/lib/http";
import {
  getStorageSettingsView,
  getStorageUsageSummary,
  saveStorageSettings,
  testS3Connection,
} from "@/lib/storage";

export const dynamic = "force-dynamic";

export async function GET(request: Request) {
  return handleApiRoute(async () => {
    await requireAdminSession(request.headers);
    const [settings, usage] = await Promise.all([
      getStorageSettingsView(),
      getStorageUsageSummary(),
    ]);
    return jsonOk({ settings, usage });
  });
}

const storageSettingsSchema = z.object({
  action: z.enum(["save", "test"]).optional().default("save"),
  enabled: z.boolean().optional().default(true),
  endpoint: z.string().trim().max(500).optional().default(""),
  region: z.string().trim().max(64).optional().default("auto"),
  bucket: z.string().trim().max(128).optional().default(""),
  accessKeyId: z.string().trim().max(256).optional().default(""),
  secretAccessKey: z.string().trim().max(512).optional(),
  publicBaseUrl: z.string().trim().max(500).optional().default(""),
  forcePathStyle: z.boolean().optional().default(true),
  perUserQuotaMb: z.number().int().min(10).max(102400).optional().default(200),
  apkRetentionCount: z.number().int().min(1).max(20).optional().default(3),
});

export async function POST(request: Request) {
  return handleApiRoute(async () => {
    await requireAdminSession(request.headers);
    const body = storageSettingsSchema.parse(await request.json());

    if (body.action === "test") {
      const result = await testS3Connection({
        endpoint: body.endpoint,
        region: body.region,
        bucket: body.bucket,
        accessKeyId: body.accessKeyId,
        secretAccessKey: body.secretAccessKey,
        forcePathStyle: body.forcePathStyle,
      });
      return jsonOk(result);
    }

    const updated = await saveStorageSettings({
      enabled: body.enabled,
      endpoint: body.endpoint,
      region: body.region,
      bucket: body.bucket,
      accessKeyId: body.accessKeyId,
      secretAccessKey: body.secretAccessKey,
      publicBaseUrl: body.publicBaseUrl,
      forcePathStyle: body.forcePathStyle,
      perUserQuotaMb: body.perUserQuotaMb,
      apkRetentionCount: body.apkRetentionCount,
    });
    return jsonOk({ settings: updated });
  });
}
