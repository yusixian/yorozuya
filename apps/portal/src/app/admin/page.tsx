import { headers } from "next/headers";
import Link from "next/link";
import { redirect } from "next/navigation";
import { ensureBootstrapAdmin, getSessionFromHeaders } from "@/lib/auth";
import { AdminConsole } from "@/components/AdminConsole";

export const dynamic = "force-dynamic";

export default async function AdminPage() {
  await ensureBootstrapAdmin();
  const hdrs = await headers();
  const sessionCtx = await getSessionFromHeaders(hdrs);

  if (!sessionCtx) {
    redirect("/login");
  }

  if (sessionCtx.user.role !== "admin") {
    return (
      <div className="flex min-h-screen flex-col items-center justify-center bg-[#141210] px-4 text-[#F4EFE6]">
        <div className="max-w-md rounded-2xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-7 text-center">
          <h1 className="text-lg font-semibold">需要管理员权限</h1>
          <p className="mt-2 text-sm text-[#9C9387]">
            当前账号（{sessionCtx.user.email}）为普通亲友账号，请在 Android 客户端中使用。
          </p>
          <div className="mt-5 flex justify-center gap-3">
            <Link
              href="/"
              className="rounded-xl bg-[#EFE9DE] px-4 py-2 text-xs font-semibold text-[#161412]"
            >
              返回官网
            </Link>
            <Link
              href="/login"
              className="rounded-xl border border-[#F4EFE6]/15 px-4 py-2 text-xs text-[#F4EFE6]"
            >
              切换账号
            </Link>
          </div>
        </div>
      </div>
    );
  }

  return (
    <AdminConsole
      currentAdmin={{
        id: sessionCtx.user.id,
        name: sessionCtx.user.name,
        email: sessionCtx.user.email,
      }}
    />
  );
}
