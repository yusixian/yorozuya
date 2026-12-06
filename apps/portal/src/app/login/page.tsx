"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";

export default function LoginPage() {
  const router = useRouter();
  const [mode, setMode] = useState<"login" | "register">("login");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [name, setName] = useState("");
  const [inviteCode, setInviteCode] = useState("");
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    setError(null);
    setNotice(null);
    setLoading(true);
    try {
      if (mode === "login") {
        const res = await fetch("/api/auth/sign-in/email", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ email: email.trim(), password }),
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok) {
          throw new Error(data?.message || data?.error || "邮箱或密码不正确");
        }
        router.push("/admin");
        router.refresh();
      } else {
        const res = await fetch("/api/v1/auth/register", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({
            email: email.trim(),
            password,
            name: name.trim(),
            inviteCode: inviteCode.trim(),
          }),
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok) {
          throw new Error(data?.error || data?.message || "注册失败");
        }
        setNotice("注册成功！现在可以直接在 Android App 中使用该邮箱与密码登录。");
        setMode("login");
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : "请求失败");
    } finally {
      setLoading(false);
    }
  }

  return (
    <div className="flex min-h-screen flex-col items-center justify-center bg-[#141210] px-4 py-12 text-[#F4EFE6]">
      <div className="w-full max-w-md rounded-2xl border border-[#F4EFE6]/10 bg-[#1F1C18] p-7">
        <div className="flex items-center gap-3">
          <img
            src="/otter-avatar.jpg"
            alt="万事屋"
            className="h-10 w-10 rounded-full border border-[#D9A773]/40 object-cover"
          />
          <div>
            <h1 className="text-lg font-semibold">万事屋控制台</h1>
            <p className="text-xs text-[#9C9387]">
              {mode === "login" ? "管理员登录或亲友账号校验" : "使用管理员邀请码注册账号"}
            </p>
          </div>
        </div>

        <div className="mt-6 grid grid-cols-2 gap-1 rounded-xl bg-[#141210] p-1 text-xs">
          <button
            type="button"
            onClick={() => {
              setMode("login");
              setError(null);
            }}
            className={`rounded-lg py-2 font-medium transition ${
              mode === "login"
                ? "bg-[#28241F] text-[#F4EFE6]"
                : "text-[#9C9387] hover:text-[#F4EFE6]"
            }`}
          >
            登录
          </button>
          <button
            type="button"
            onClick={() => {
              setMode("register");
              setError(null);
            }}
            className={`rounded-lg py-2 font-medium transition ${
              mode === "register"
                ? "bg-[#28241F] text-[#F4EFE6]"
                : "text-[#9C9387] hover:text-[#F4EFE6]"
            }`}
          >
            邀请码注册
          </button>
        </div>

        <form onSubmit={handleSubmit} className="mt-5 space-y-4">
          {mode === "register" && (
            <>
              <div>
                <label className="mb-1 block text-xs text-[#9C9387]">昵称</label>
                <input
                  required
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                  placeholder="例如：妹妹"
                  className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3.5 py-2.5 text-sm text-[#F4EFE6] outline-none focus:border-[#D9A773]"
                />
              </div>
              <div>
                <label className="mb-1 block text-xs text-[#9C9387]">邀请码</label>
                <input
                  required
                  value={inviteCode}
                  onChange={(e) => setInviteCode(e.target.value)}
                  placeholder="YRZ-XXXX-XXXX"
                  className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3.5 py-2.5 font-mono text-sm uppercase text-[#F4EFE6] outline-none focus:border-[#D9A773]"
                />
              </div>
            </>
          )}

          <div>
            <label className="mb-1 block text-xs text-[#9C9387]">邮箱</label>
            <input
              type="email"
              required
              autoComplete="email"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              placeholder="name@example.com"
              className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3.5 py-2.5 text-sm text-[#F4EFE6] outline-none focus:border-[#D9A773]"
            />
          </div>

          <div>
            <label className="mb-1 block text-xs text-[#9C9387]">密码</label>
            <input
              type="password"
              required
              minLength={6}
              autoComplete={mode === "login" ? "current-password" : "new-password"}
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              placeholder="至少 6 位"
              className="w-full rounded-xl border border-[#F4EFE6]/15 bg-[#141210] px-3.5 py-2.5 text-sm text-[#F4EFE6] outline-none focus:border-[#D9A773]"
            />
          </div>

          {error && (
            <div className="rounded-xl border border-[#E05263]/40 bg-[#E05263]/10 px-3.5 py-2.5 text-xs text-[#E05263]">
              {error}
            </div>
          )}
          {notice && (
            <div className="rounded-xl border border-[#88B397]/40 bg-[#88B397]/10 px-3.5 py-2.5 text-xs text-[#88B397]">
              {notice}
            </div>
          )}

          <button
            type="submit"
            disabled={loading}
            className="w-full rounded-xl bg-[#EFE9DE] py-2.5 text-sm font-semibold text-[#161412] transition hover:bg-[#F7F2EA] disabled:opacity-50"
          >
            {loading ? "处理中..." : mode === "login" ? "登录控制台" : "完成注册"}
          </button>
        </form>

        <div className="mt-5 text-center text-xs text-[#9C9387]">
          <Link href="/" className="hover:text-[#F4EFE6]">
            ← 返回官网首页
          </Link>
        </div>
      </div>
    </div>
  );
}
