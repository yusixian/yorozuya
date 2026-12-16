import type { ProviderProfile } from "./spec";

export interface AiImagePart {
  mimeType: string;
  base64Data: string;
}

export interface AiMessage {
  role: "user" | "assistant";
  text: string;
  images?: AiImagePart[];
}

export interface StreamCompletionRequest {
  provider: ProviderProfile;
  model?: string;
  systemPrompt?: string;
  messages: AiMessage[];
  portalBaseUrl?: string;
  portalBearerToken?: string;
  signal?: AbortSignal;
  onDelta?: (delta: string) => void;
}

export interface StreamCompletionResult {
  text: string;
  model: string;
  latencyMs: number;
}

export function redactSecret(raw: string): string {
  const trimmed = raw.trim();
  if (!trimmed) return "";
  if (trimmed.length <= 8) return "••••••••";
  return `${trimmed.slice(0, 4)}••••${trimmed.slice(-4)}`;
}

async function* parseSseStream(stream: ReadableStream<Uint8Array>): AsyncGenerator<string> {
  const reader = stream.getReader();
  const decoder = new TextDecoder();
  let buffer = "";

  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      buffer += decoder.decode(value, { stream: true });

      const lines = buffer.split(/\r?\n/);
      buffer = lines.pop() ?? "";

      for (const line of lines) {
        const trimmed = line.trim();
        if (!trimmed || trimmed.startsWith(":")) continue;
        if (trimmed.startsWith("data:")) {
          const data = trimmed.slice(5).trim();
          if (data === "[DONE]") return;
          yield data;
        }
      }
    }
    const tail = buffer.trim();
    if (tail.startsWith("data:")) {
      const data = tail.slice(5).trim();
      if (data && data !== "[DONE]") yield data;
    }
  } finally {
    reader.releaseLock();
  }
}

export function buildOpenAiPayload(req: StreamCompletionRequest): Record<string, unknown> {
  const model = req.model || req.provider.defaultModel;
  const messages: Array<Record<string, unknown>> = [];

  if (req.systemPrompt?.trim()) {
    messages.push({ role: "system", content: req.systemPrompt.trim() });
  }

  for (const msg of req.messages) {
    if (msg.images && msg.images.length > 0 && msg.role === "user") {
      const content: Array<Record<string, unknown>> = [];
      if (msg.text.trim()) {
        content.push({ type: "text", text: msg.text });
      }
      for (const img of msg.images) {
        content.push({
          type: "image_url",
          image_url: { url: `data:${img.mimeType};base64,${img.base64Data}` },
        });
      }
      messages.push({ role: "user", content });
    } else {
      messages.push({ role: msg.role, content: msg.text });
    }
  }

  return { model, stream: true, messages };
}

export function buildGeminiPayload(req: StreamCompletionRequest): Record<string, unknown> {
  const contents = req.messages.map((msg) => {
    const parts: Array<Record<string, unknown>> = [];
    if (msg.text.trim()) {
      parts.push({ text: msg.text });
    }
    if (msg.images && msg.role === "user") {
      for (const img of msg.images) {
        parts.push({
          inline_data: {
            mime_type: img.mimeType,
            data: img.base64Data,
          },
        });
      }
    }
    return {
      role: msg.role === "assistant" ? "model" : "user",
      parts,
    };
  });

  const payload: Record<string, unknown> = { contents };
  if (req.systemPrompt?.trim()) {
    payload.system_instruction = {
      parts: [{ text: req.systemPrompt.trim() }],
    };
  }
  return payload;
}

export function extractDeltaFromSseJson(
  protocol: "gemini_native" | "openai_compatible",
  jsonLine: string,
): string {
  try {
    const parsed = JSON.parse(jsonLine) as Record<string, unknown>;
    if (protocol === "openai_compatible") {
      const choices = parsed.choices as Array<{ delta?: { content?: string } }> | undefined;
      return choices?.[0]?.delta?.content ?? "";
    }
    const candidates = parsed.candidates as
      | Array<{ content?: { parts?: Array<{ text?: string }> } }>
      | undefined;
    const parts = candidates?.[0]?.content?.parts ?? [];
    return parts.map((p) => p.text ?? "").join("");
  } catch {
    return "";
  }
}

export async function streamAiCompletion(
  req: StreamCompletionRequest,
): Promise<StreamCompletionResult> {
  const start = Date.now();
  const model = req.model || req.provider.defaultModel;

  let response: Response;

  if (req.provider.usePortalProxy && req.portalBaseUrl) {
    const proxyUrl = `${req.portalBaseUrl.replace(/\/+$/, "")}/api/v1/ai/proxy`;
    const headers: Record<string, string> = {
      "Content-Type": "application/json",
    };
    if (req.portalBearerToken) {
      headers.Authorization = `Bearer ${req.portalBearerToken}`;
    }
    const body =
      req.provider.protocol === "gemini_native"
        ? buildGeminiPayload(req)
        : buildOpenAiPayload(req);

    response = await fetch(proxyUrl, {
      method: "POST",
      headers,
      credentials: "include",
      signal: req.signal,
      body: JSON.stringify({
        cloudProfileId: req.provider.cloudProfileId,
        protocol: req.provider.protocol,
        baseUrl: req.provider.cloudProfileId ? undefined : req.provider.baseUrl,
        apiKey: req.provider.cloudProfileId ? undefined : req.provider.apiKey,
        model,
        payload: body,
      }),
    });
  } else if (req.provider.protocol === "gemini_native") {
    const base = req.provider.baseUrl.replace(/\/+$/, "");
    const url = `${base}/v1beta/models/${encodeURIComponent(model)}:streamGenerateContent?alt=sse`;
    response = await fetch(url, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "x-goog-api-key": req.provider.apiKey ?? "",
      },
      signal: req.signal,
      body: JSON.stringify(buildGeminiPayload(req)),
    });
  } else {
    const base = req.provider.baseUrl.replace(/\/+$/, "");
    const endpoint = base.endsWith("/chat/completions") ? base : `${base}/chat/completions`;
    response = await fetch(endpoint, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${req.provider.apiKey ?? ""}`,
      },
      signal: req.signal,
      body: JSON.stringify(buildOpenAiPayload(req)),
    });
  }

  if (!response.ok) {
    const errText = await response.text().catch(() => "");
    throw new Error(`AI 请求失败 (${response.status}): ${errText.slice(0, 240) || response.statusText}`);
  }

  if (!response.body) {
    throw new Error("AI 响应流为空");
  }

  let fullText = "";
  for await (const jsonLine of parseSseStream(response.body)) {
    const delta = extractDeltaFromSseJson(req.provider.protocol, jsonLine);
    if (delta) {
      fullText += delta;
      req.onDelta?.(delta);
    }
  }

  return {
    text: fullText,
    model,
    latencyMs: Date.now() - start,
  };
}
