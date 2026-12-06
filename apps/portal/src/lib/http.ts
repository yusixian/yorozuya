import { NextResponse } from "next/server";
import { ZodError } from "zod";
import { HttpError } from "./auth";

export function jsonOk<T>(data: T, status = 200): NextResponse {
  return NextResponse.json(data, { status });
}

export function jsonError(message: string, status = 400, details?: unknown): NextResponse {
  return NextResponse.json(
    {
      error: message,
      ...(details !== undefined ? { details } : {}),
    },
    { status },
  );
}

export async function handleApiRoute(fn: () => Promise<NextResponse>): Promise<NextResponse> {
  try {
    return await fn();
  } catch (err) {
    if (err instanceof HttpError) {
      return jsonError(err.message, err.status);
    }
    if (err instanceof ZodError) {
      return jsonError(err.issues[0]?.message || "请求参数无效", 400, err.issues);
    }
    console.error("[portal-api-error]", err);
    const message = err instanceof Error ? err.message : "服务器内部错误";
    return jsonError(message, 500);
  }
}
