import { z } from "zod";
import { getSessionFromHeaders } from "@/lib/auth";
import { generateUuidV7, sanitizeDiagnosticText } from "@/lib/crypto";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { bugReports } from "@/lib/db/schema";
import { handleApiRoute, jsonOk } from "@/lib/http";

const requestLogItemSchema = z.object({
  operation: z.string().max(64),
  protocol: z.string().max(32),
  model: z.string().max(120).nullable().optional(),
  httpStatus: z.number().int().nullable().optional(),
  success: z.boolean(),
  latencyMs: z.number().int().min(0),
  summary: z.string().max(600),
  createdAt: z.string().max(64),
});

const bugReportSchema = z.object({
  category: z.enum([
    "crash",
    "ai_error",
    "screen_lens",
    "audio_vision",
    "ui_issue",
    "suggestion",
    "other",
  ]),
  description: z.string().trim().min(1, "请简单描述遇到的问题").max(4000),
  appVersion: z.string().trim().max(40).optional().default(""),
  versionCode: z.number().int().min(0).optional().default(0),
  gitSha: z.string().trim().max(40).optional().default(""),
  deviceInfo: z.string().trim().max(300).optional().default(""),
  currentRoute: z.string().trim().max(120).optional().default(""),
  crashReport: z.string().max(24_000).optional().default(""),
  recentRequestLogs: z.array(requestLogItemSchema).max(20).optional().default([]),
  screenshotObjectIds: z.array(z.string().max(64)).max(3).optional().default([]),
});

export async function POST(request: Request) {
  return handleApiRoute(async () => {
    await ensureDatabaseSchema();
    const sessionCtx = await getSessionFromHeaders(request.headers);
    const body = bugReportSchema.parse(await request.json());

    const id = generateUuidV7();
    const sanitizedLogs = body.recentRequestLogs.map((item) => ({
      ...item,
      summary: sanitizeDiagnosticText(item.summary).slice(0, 600),
    }));

    const [created] = await db
      .insert(bugReports)
      .values({
        id,
        userId: sessionCtx?.user.id ?? null,
        reporterName: sessionCtx?.user.name ?? "未登录用户",
        category: body.category,
        description: sanitizeDiagnosticText(body.description),
        status: "open",
        appVersion: body.appVersion,
        versionCode: body.versionCode,
        gitSha: body.gitSha,
        deviceInfo: body.deviceInfo,
        currentRoute: body.currentRoute,
        crashReport: sanitizeDiagnosticText(body.crashReport),
        recentRequestLogs: sanitizedLogs,
        screenshotObjectIds: body.screenshotObjectIds,
      })
      .returning({ id: bugReports.id, createdAt: bugReports.createdAt });

    return jsonOk(
      {
        id: created.id,
        createdAt: created.createdAt.toISOString(),
      },
      201,
    );
  });
}
