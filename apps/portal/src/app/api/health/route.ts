import { NextResponse } from "next/server";
import { ensureBootstrapAdmin } from "@/lib/auth";
import { ensureDatabaseSchema, getPool } from "@/lib/db";

export const dynamic = "force-dynamic";

export async function GET() {
  try {
    await ensureDatabaseSchema();
    await ensureBootstrapAdmin();
    await getPool().query("SELECT 1");
    return NextResponse.json({
      ok: true,
      service: "yorozuya-portal",
      timestamp: new Date().toISOString(),
    });
  } catch (err) {
    console.error("[health-check-failed]", err);
    return NextResponse.json(
      {
        ok: false,
        error: err instanceof Error ? err.message : "Database unavailable",
      },
      { status: 503 },
    );
  }
}
