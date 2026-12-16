const DEFAULT_DEV_ORIGINS = [
  "http://localhost:5173",
  "http://127.0.0.1:5173",
  "http://localhost:4173",
  "http://127.0.0.1:4173",
];

export function parseAllowedCorsOrigins(rawEnv?: string): string[] {
  const raw = rawEnv ?? process.env.CORS_ALLOWED_ORIGINS ?? "";
  const configured = raw
    .split(",")
    .map((item) => item.trim().replace(/\/+$/, ""))
    .filter(Boolean);
  if (configured.length > 0) {
    return configured;
  }
  return process.env.NODE_ENV === "production" ? [] : DEFAULT_DEV_ORIGINS;
}

export function resolveCorsOrigin(requestOrigin: string | null, rawEnv?: string): string | null {
  if (!requestOrigin) return null;
  const normalized = requestOrigin.trim().replace(/\/+$/, "");
  const allowed = parseAllowedCorsOrigins(rawEnv);
  if (allowed.includes("*")) {
    return normalized;
  }
  return allowed.includes(normalized) ? normalized : null;
}

export function buildCorsHeaders(origin: string): Record<string, string> {
  return {
    "Access-Control-Allow-Origin": origin,
    "Access-Control-Allow-Credentials": "true",
    "Access-Control-Allow-Methods": "GET, POST, PUT, PATCH, DELETE, OPTIONS",
    "Access-Control-Allow-Headers": "Authorization, Content-Type, X-Requested-With",
    "Access-Control-Max-Age": "600",
    Vary: "Origin",
  };
}
