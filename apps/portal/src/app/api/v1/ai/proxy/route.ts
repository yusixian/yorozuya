import { NextResponse } from "next/server";
import { z } from "zod";
import { getAssignedCloudAiProfiles } from "@/lib/ai-configs";
import { requireUserSession } from "@/lib/auth";
import { handleApiRoute, jsonError } from "@/lib/http";

export const dynamic = "force-dynamic";

const proxySchema = z.object({
  cloudProfileId: z.string().trim().min(1).optional(),
  protocol: z.enum(["gemini_native", "openai_compatible"]).optional(),
  baseUrl: z.string().url().optional(),
  apiKey: z.string().min(1).optional(),
  model: z.string().trim().min(1).max(200),
  payload: z.record(z.string(), z.unknown()),
});

function isSafeExternalUrl(rawUrl: string): boolean {
  try {
    const parsed = new URL(rawUrl);
    if (parsed.protocol !== "https:" && parsed.protocol !== "http:") {
      return false;
    }
    const host = parsed.hostname.toLowerCase();
    if (
      host === "localhost" ||
      host === "127.0.0.1" ||
      host === "::1" ||
      host.startsWith("169.254.") ||
      host.startsWith("10.") ||
      host.startsWith("192.168.")
    ) {
      return false;
    }
    return true;
  } catch {
    return false;
  }
}

export async function POST(request: Request) {
  return handleApiRoute(async () => {
    const body = proxySchema.parse(await request.json());

    let protocol: "gemini_native" | "openai_compatible";
    let baseUrl: string;
    let apiKey: string;
    let extraHeaders: Record<string, string> = {};

    if (body.cloudProfileId) {
      // 托管模式：服务端解密并直接请求，API Key 永不下发浏览器
      const ctx = await requireUserSession(request.headers);
      const profiles = await getAssignedCloudAiProfiles(ctx.user.id);
      const matched = profiles.find((p) => p.cloudProfileId === body.cloudProfileId);
      if (!matched) {
        return jsonError("未找到已分配的云端 AI 配置", 404);
      }
      protocol = matched.protocol;
      baseUrl = matched.baseUrl;
      apiKey = matched.apiKey;
      extraHeaders = matched.extraHeaders;
    } else {
      // 无状态 BYOK 转发模式：不落盘 Key，仅解决浏览器 CORS
      if (!body.protocol || !body.baseUrl || !body.apiKey) {
        return jsonError("无状态转发模式需提供 protocol、baseUrl 与 apiKey", 400);
      }
      if (!isSafeExternalUrl(body.baseUrl)) {
        return jsonError("目标 baseUrl 不允许指向内网或回环地址", 400);
      }
      protocol = body.protocol;
      baseUrl = body.baseUrl;
      apiKey = body.apiKey;
    }

    const cleanBase = baseUrl.replace(/\/+$/, "");
    let targetUrl: string;
    const headers: Record<string, string> = {
      "Content-Type": "application/json",
      ...extraHeaders,
    };

    if (protocol === "gemini_native") {
      targetUrl = `${cleanBase}/v1beta/models/${encodeURIComponent(body.model)}:streamGenerateContent?alt=sse`;
      headers["x-goog-api-key"] = apiKey;
    } else {
      targetUrl = cleanBase.endsWith("/chat/completions")
        ? cleanBase
        : `${cleanBase}/chat/completions`;
      headers.Authorization = `Bearer ${apiKey}`;
    }

    const upstream = await fetch(targetUrl, {
      method: "POST",
      headers,
      body: JSON.stringify(body.payload),
      signal: request.signal,
    });

    if (!upstream.ok || !upstream.body) {
      const errBody = await upstream.text().catch(() => "");
      return jsonError(
        `上游 AI 接口异常 (${upstream.status}): ${errBody.slice(0, 240) || upstream.statusText}`,
        upstream.status >= 400 && upstream.status < 600 ? upstream.status : 502,
      );
    }

    return new NextResponse(upstream.body, {
      status: 200,
      headers: {
        "Content-Type": "text/event-stream; charset=utf-8",
        "Cache-Control": "no-cache, no-transform",
        Connection: "keep-alive",
      },
    });
  });
}
