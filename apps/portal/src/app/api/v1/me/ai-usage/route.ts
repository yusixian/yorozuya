import { z } from "zod";
import { recordUserAiUsageEvents } from "@/lib/ai-usage";
import { requireUserSession } from "@/lib/auth";
import { handleApiRoute, jsonError, jsonOk } from "@/lib/http";

export const dynamic = "force-dynamic";

const RATE_WINDOW_MS = 60_000;
const RATE_MAX_REQUESTS = 60;
const rateBuckets = new Map<string, { count: number; resetAt: number }>();

function checkRateLimit(userId: string): boolean {
  const now = Date.now();
  const bucket = rateBuckets.get(userId);
  if (!bucket || now >= bucket.resetAt) {
    rateBuckets.set(userId, { count: 1, resetAt: now + RATE_WINDOW_MS });
    return true;
  }
  if (bucket.count >= RATE_MAX_REQUESTS) {
    return false;
  }
  bucket.count += 1;
  return true;
}

const usageEventSchema = z.object({
  id: z.string().trim().min(4).max(64),
  cloudProfileId: z.string().trim().max(64).nullable().optional(),
  profileName: z.string().trim().max(80).optional().default(""),
  protocol: z.string().trim().max(40).optional().default("openai_compatible"),
  model: z.string().trim().max(120).nullable().optional(),
  operation: z.string().trim().min(1).max(40),
  scene: z.string().trim().max(40).optional().default("other"),
  success: z.boolean(),
  httpStatus: z.number().int().min(100).max(599).nullable().optional(),
  latencyMs: z.number().int().min(0).max(600_000).optional().default(0),
  inputTokens: z.number().int().min(0).max(50_000_000).nullable().optional(),
  outputTokens: z.number().int().min(0).max(50_000_000).nullable().optional(),
  occurredAt: z.string().trim().min(8).max(64),
});

const batchSchema = z.object({
  events: z.array(usageEventSchema).min(1).max(50),
});

export async function POST(request: Request) {
  return handleApiRoute(async () => {
    const ctx = await requireUserSession(request.headers);
    if (!checkRateLimit(ctx.user.id)) {
      return jsonError("上报过于频繁，请稍后重试", 429);
    }
    const body = batchSchema.parse(await request.json());
    const result = await recordUserAiUsageEvents(ctx.user.id, body.events);
    return jsonOk(result, 201);
  });
}
