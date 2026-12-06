import { toNextJsHandler } from "better-auth/next-js";
import { auth, ensureBootstrapAdmin } from "@/lib/auth";
import { ensureDatabaseSchema } from "@/lib/db";

const handlers = toNextJsHandler(auth);

export async function GET(request: Request) {
  await ensureDatabaseSchema();
  await ensureBootstrapAdmin();
  return handlers.GET(request);
}

export async function POST(request: Request) {
  await ensureDatabaseSchema();
  await ensureBootstrapAdmin();
  return handlers.POST(request);
}
