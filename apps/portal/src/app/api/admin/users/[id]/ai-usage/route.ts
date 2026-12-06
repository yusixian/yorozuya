import { eq } from "drizzle-orm";
import { getAdminUserAiUsageDetail } from "@/lib/ai-usage";
import { requireAdminSession } from "@/lib/auth";
import { db, ensureDatabaseSchema } from "@/lib/db";
import { user } from "@/lib/db/schema";
import { handleApiRoute, jsonError, jsonOk } from "@/lib/http";

export const dynamic = "force-dynamic";

export async function GET(
  request: Request,
  context: { params: Promise<{ id: string }> },
) {
  return handleApiRoute(async () => {
    await requireAdminSession(request.headers);
    await ensureDatabaseSchema();
    const { id } = await context.params;
    const userId = id?.trim();
    if (!userId) return jsonError("缺少用户 ID", 400);

    const [target] = await db
      .select({ id: user.id, name: user.name, email: user.email })
      .from(user)
      .where(eq(user.id, userId))
      .limit(1);
    if (!target) return jsonError("用户不存在", 404);

    const { searchParams } = new URL(request.url);
    const daysParam = Number(searchParams.get("days") ?? "30");
    const dateParam = searchParams.get("date");
    const tzParam = searchParams.get("tzOffsetMin");
    const tzOffsetMin = tzParam !== null ? Number(tzParam) : undefined;

    const detail = await getAdminUserAiUsageDetail(userId, {
      kpiDays: daysParam === 7 || daysParam === 90 ? daysParam : 30,
      calendarDays: 91,
      selectedDate: dateParam,
      tzOffsetMin,
    });

    return jsonOk({
      user: target,
      ...detail,
    });
  });
}
