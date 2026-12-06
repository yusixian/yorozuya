import { desc, eq } from "drizzle-orm";
import { z } from "zod";
import { requireAdminSession } from "@/lib/auth";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { bugReports } from "@/lib/db/schema";
import { handleApiRoute, jsonError, jsonOk } from "@/lib/http";

export const dynamic = "force-dynamic";

export async function GET(request: Request) {
  return handleApiRoute(async () => {
    await requireAdminSession(request.headers);
    await ensureDatabaseSchema();
    const { searchParams } = new URL(request.url);
    const status = searchParams.get("status")?.trim();

    const rows =
      status && status !== "all"
        ? await db
            .select()
            .from(bugReports)
            .where(eq(bugReports.status, status))
            .orderBy(desc(bugReports.createdAt))
            .limit(100)
        : await db
            .select()
            .from(bugReports)
            .orderBy(desc(bugReports.createdAt))
            .limit(100);

    return jsonOk({
      reports: rows.map((r) => ({
        id: r.id,
        userId: r.userId,
        reporterName: r.reporterName,
        category: r.category,
        description: r.description,
        status: r.status,
        appVersion: r.appVersion,
        versionCode: r.versionCode,
        gitSha: r.gitSha,
        deviceInfo: r.deviceInfo,
        currentRoute: r.currentRoute,
        crashReport: r.crashReport,
        recentRequestLogs: r.recentRequestLogs,
        screenshotObjectIds: r.screenshotObjectIds,
        adminNote: r.adminNote,
        createdAt: r.createdAt.toISOString(),
        updatedAt: r.updatedAt.toISOString(),
      })),
    });
  });
}

export async function PATCH(request: Request) {
  return handleApiRoute(async () => {
    await requireAdminSession(request.headers);
    await ensureDatabaseSchema();
    const body = z
      .object({
        id: z.string().min(1),
        status: z.enum(["open", "triaged", "fixed", "wontfix"]).optional(),
        adminNote: z.string().max(4000).optional(),
      })
      .parse(await request.json());

    const updated = await db
      .update(bugReports)
      .set({
        ...(body.status !== undefined ? { status: body.status } : {}),
        ...(body.adminNote !== undefined ? { adminNote: body.adminNote } : {}),
        updatedAt: new Date(),
      })
      .where(eq(bugReports.id, body.id))
      .returning({ id: bugReports.id });

    if (updated.length === 0) return jsonError("未找到对应 Bug 反馈", 404);
    return jsonOk({ ok: true });
  });
}
