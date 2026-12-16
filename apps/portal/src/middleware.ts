import { NextResponse, type NextRequest } from "next/server";
import { buildCorsHeaders, resolveCorsOrigin } from "./lib/cors";

export function middleware(request: NextRequest) {
  const origin = resolveCorsOrigin(request.headers.get("origin"));

  if (request.method === "OPTIONS") {
    const res = new NextResponse(null, { status: 204 });
    if (origin) {
      for (const [k, v] of Object.entries(buildCorsHeaders(origin))) {
        res.headers.set(k, v);
      }
    }
    return res;
  }

  const res = NextResponse.next();
  if (origin) {
    for (const [k, v] of Object.entries(buildCorsHeaders(origin))) {
      res.headers.set(k, v);
    }
  }
  return res;
}

export const config = {
  matcher: ["/api/v1/:path*", "/api/auth/:path*"],
};
