import { betterAuth } from "better-auth";
import { drizzleAdapter } from "better-auth/adapters/drizzle";
import { admin } from "better-auth/plugins/admin";
import { bearer } from "better-auth/plugins/bearer";
import { nextCookies } from "better-auth/next-js";
import { APIError, createAuthMiddleware } from "better-auth/api";
import { eq } from "drizzle-orm";
import { generateUuidV7 } from "./crypto";
import { db, ensureDatabaseSchema } from "./db";
import * as schema from "./db/schema";

const INTERNAL_INVITE_HEADER = "x-yorozuya-internal-signup";

function resolveBaseUrl(): string {
  return (
    process.env.BETTER_AUTH_URL?.trim() ||
    process.env.NEXT_PUBLIC_APP_URL?.trim() ||
    "http://localhost:3000"
  ).replace(/\/+$/, "");
}

function resolveSecret(): string {
  return (
    process.env.BETTER_AUTH_SECRET?.trim() ||
    "dev-only-insecure-secret-please-set-better-auth-secret-in-prod"
  );
}

export const auth = betterAuth({
  appName: "Yorozuya Portal",
  baseURL: resolveBaseUrl(),
  secret: resolveSecret(),
  database: drizzleAdapter(db, {
    provider: "pg",
    schema: {
      user: schema.user,
      session: schema.session,
      account: schema.account,
      verification: schema.verification,
    },
  }),
  emailAndPassword: {
    enabled: true,
    requireEmailVerification: false,
    minPasswordLength: 6,
    maxPasswordLength: 128,
  },
  session: {
    expiresIn: 60 * 60 * 24 * 30, // 30 天会话，亲友移动端免频繁重登
    updateAge: 60 * 60 * 24,
  },
  advanced: {
    database: {
      generateId: () => generateUuidV7(),
    },
  },
  hooks: {
    before: createAuthMiddleware(async (ctx) => {
      // 禁止外部直接绕过邀请码调用公开 /api/auth/sign-up/email
      if (ctx.path === "/sign-up/email") {
        const internal = ctx.headers?.get(INTERNAL_INVITE_HEADER);
        if (internal !== resolveSecret()) {
          throw new APIError("FORBIDDEN", {
            message: "请使用邀请码注册入口（/api/v1/auth/register）完成注册",
          });
        }
      }
    }),
  },
  plugins: [
    bearer(),
    admin({
      defaultRole: "user",
      adminRoles: ["admin"],
    }),
    nextCookies(),
  ],
});

export function getInternalSignupHeaders(): Headers {
  const headers = new Headers();
  headers.set(INTERNAL_INVITE_HEADER, resolveSecret());
  return headers;
}

export type SessionContext = {
  user: {
    id: string;
    name: string;
    email: string;
    role: string;
    banned: boolean;
  };
  session: {
    id: string;
    token: string;
    expiresAt: Date;
  };
};

export async function getSessionFromHeaders(headers: Headers): Promise<SessionContext | null> {
  await ensureDatabaseSchema();
  const res = await auth.api.getSession({ headers });
  if (!res?.user || !res?.session) return null;
  const role = (res.user as { role?: string | null }).role || "user";
  const banned = Boolean((res.user as { banned?: boolean | null }).banned);
  if (banned) return null;
  return {
    user: {
      id: res.user.id,
      name: res.user.name,
      email: res.user.email,
      role,
      banned,
    },
    session: {
      id: res.session.id,
      token: res.session.token,
      expiresAt: new Date(res.session.expiresAt),
    },
  };
}

export async function requireUserSession(headers: Headers): Promise<SessionContext> {
  const ctx = await getSessionFromHeaders(headers);
  if (!ctx) {
    throw new HttpError(401, "未登录或会话已失效");
  }
  return ctx;
}

export async function requireAdminSession(headers: Headers): Promise<SessionContext> {
  const ctx = await requireUserSession(headers);
  if (ctx.user.role !== "admin") {
    throw new HttpError(403, "需要管理员权限");
  }
  return ctx;
}

export class HttpError extends Error {
  status: number;
  constructor(status: number, message: string) {
    super(message);
    this.status = status;
  }
}

let bootstrapPromise: Promise<void> | null = null;

/**
 * 首次冷启动自动创建环境变量指定的管理员账号（幂等，若库里已有管理员则跳过）。
 */
export async function ensureBootstrapAdmin(): Promise<void> {
  if (!bootstrapPromise) {
    bootstrapPromise = (async () => {
      await ensureDatabaseSchema();
      const existingAdmins = await db
        .select({ id: schema.user.id })
        .from(schema.user)
        .where(eq(schema.user.role, "admin"))
        .limit(1);

      if (existingAdmins.length > 0) return;

      const email = process.env.ADMIN_BOOTSTRAP_EMAIL?.trim().toLowerCase();
      const password = process.env.ADMIN_BOOTSTRAP_PASSWORD?.trim();
      const name = process.env.ADMIN_BOOTSTRAP_NAME?.trim() || "Yorozuya Admin";
      if (!email || !password) return;

      const existingByEmail = await db
        .select({ id: schema.user.id })
        .from(schema.user)
        .where(eq(schema.user.email, email))
        .limit(1);

      if (existingByEmail.length > 0) {
        await db
          .update(schema.user)
          .set({ role: "admin", updatedAt: new Date() })
          .where(eq(schema.user.id, existingByEmail[0].id));
        return;
      }

      const created = await auth.api.signUpEmail({
        body: { email, password, name },
        headers: getInternalSignupHeaders(),
      });
      if (created?.user?.id) {
        await db
          .update(schema.user)
          .set({ role: "admin", emailVerified: true, updatedAt: new Date() })
          .where(eq(schema.user.id, created.user.id));
      }
    })().catch((err) => {
      bootstrapPromise = null;
      throw err;
    });
  }
  return bootstrapPromise;
}
