"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { ArrowRight, Loader2, ShieldCheck } from "lucide-react";
import SpotlightCard from "@/components/SpotlightCard";
import { api } from "@/lib/api";
import { saveAuth } from "@/lib/auth";

/**
 * Shared accessible Login / Signup card highlighted with React Bits SpotlightCard.
 * @param {{mode: "login"|"signup"}} props
 */
export default function AuthForm({ mode }) {
  const router = useRouter();
  const isSignup = mode === "signup";
  const [name, setName] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState("");

  async function handleSubmit(e) {
    e.preventDefault();
    setError("");

    const trimmedEmail = email.trim();
    if (isSignup && name.trim().length < 1) {
      setError("Please enter your display name.");
      return;
    }
    if (!trimmedEmail) {
      setError("Please enter your email address.");
      return;
    }
    if (password.length < 8) {
      setError("Password must be at least 8 characters.");
      return;
    }

    setSubmitting(true);
    try {
      const res = isSignup
        ? await api.signup({ name: name.trim(), email: trimmedEmail, password })
        : await api.login({ email: trimmedEmail, password });
      saveAuth(res.token, res.user);
      router.push("/matches/demo/");
    } catch (err) {
      const fieldMsg = err?.fieldErrors ? Object.values(err.fieldErrors)[0] : "";
      setError(fieldMsg || err?.message || "Authentication failed. Please try again.");
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <main className="mx-auto flex min-h-[calc(100vh-3.5rem)] w-full max-w-md flex-col justify-center px-4 py-10">
      <SpotlightCard
        spotlightColor="rgba(16, 185, 129, 0.28)"
        intensity={0.2}
        borderGlow={0.55}
        className="rounded-2xl border border-[var(--border)] bg-[var(--surface)] p-6 sm:p-7"
      >
        <div className="mb-6">
          <div className="mb-3 inline-flex items-center gap-1.5 rounded-full border border-emerald-500/25 bg-emerald-500/10 px-2.5 py-1 text-[11px] font-medium text-emerald-300">
            <ShieldCheck className="h-3.5 w-3.5" aria-hidden="true" />
            {isSignup ? "Create fan account" : "Welcome back"}
          </div>
          <h1 className="text-2xl font-bold tracking-tight text-white">
            {isSignup ? "Join Krikbuzz Live" : "Sign in to Krikbuzz Live"}
          </h1>
          <p className="mt-1.5 text-sm text-[var(--muted)]">
            {isSignup
              ? "Predict overs, climb the live leaderboard, chat, and ask the match AI."
              : "Pick up your predictions, chat, and live match Q&A."}
          </p>
        </div>

        <form onSubmit={handleSubmit} className="space-y-4" noValidate>
          {isSignup && (
            <div>
              <label htmlFor="auth-name" className="mb-1.5 block text-xs font-medium text-emerald-100">
                Display name
              </label>
              <input
                id="auth-name"
                name="name"
                type="text"
                autoComplete="name"
                required
                maxLength={80}
                value={name}
                onChange={(e) => setName(e.target.value)}
                placeholder="Virat Fan"
                className="w-full rounded-xl border border-[var(--border-strong)] bg-[#0b120f] px-3.5 py-2.5 text-sm text-white placeholder:text-[#5d776c] transition focus:border-emerald-400"
              />
            </div>
          )}

          <div>
            <label htmlFor="auth-email" className="mb-1.5 block text-xs font-medium text-emerald-100">
              Email address
            </label>
            <input
              id="auth-email"
              name="email"
              type="email"
              autoComplete="email"
              required
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              placeholder="fan@example.com"
              className="w-full rounded-xl border border-[var(--border-strong)] bg-[#0b120f] px-3.5 py-2.5 text-sm text-white placeholder:text-[#5d776c] transition focus:border-emerald-400"
            />
          </div>

          <div>
            <label htmlFor="auth-password" className="mb-1.5 block text-xs font-medium text-emerald-100">
              Password
            </label>
            <input
              id="auth-password"
              name="password"
              type="password"
              autoComplete={isSignup ? "new-password" : "current-password"}
              required
              minLength={8}
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              placeholder={isSignup ? "At least 8 characters" : "Enter your password"}
              className="w-full rounded-xl border border-[var(--border-strong)] bg-[#0b120f] px-3.5 py-2.5 text-sm text-white placeholder:text-[#5d776c] transition focus:border-emerald-400"
            />
          </div>

          {error && (
            <div
              role="alert"
              className="rounded-xl border border-rose-500/40 bg-rose-500/12 px-3.5 py-2.5 text-xs text-rose-200"
            >
              {error}
            </div>
          )}

          <button
            type="submit"
            disabled={submitting}
            className="flex w-full items-center justify-center gap-2 rounded-xl bg-emerald-500 px-4 py-2.5 text-sm font-semibold text-[#04120c] transition hover:bg-emerald-400 disabled:cursor-not-allowed disabled:opacity-60"
          >
            {submitting ? (
              <>
                <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" />
                {isSignup ? "Creating account..." : "Signing in..."}
              </>
            ) : (
              <>
                {isSignup ? "Create account" : "Sign in"}
                <ArrowRight className="h-4 w-4" aria-hidden="true" />
              </>
            )}
          </button>
        </form>

        <p className="mt-5 text-center text-xs text-[var(--muted)]">
          {isSignup ? "Already have an account? " : "New to Krikbuzz Live? "}
          <Link
            href={isSignup ? "/login" : "/signup"}
            className="font-semibold text-emerald-400 underline-offset-4 hover:underline"
          >
            {isSignup ? "Sign in" : "Create one"}
          </Link>
        </p>
      </SpotlightCard>
    </main>
  );
}
