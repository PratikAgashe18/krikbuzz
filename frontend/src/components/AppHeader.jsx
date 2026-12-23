"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { LogOut, Radio, User } from "lucide-react";
import { clearAuth, loadAuth } from "@/lib/auth";

/**
 * Persistent top navigation bar displaying auth status and live brand mark.
 * @param {{showBackToMatches?: boolean}} props
 */
export default function AppHeader({ showBackToMatches = false }) {
  const [user, setUser] = useState(null);
  const [hydrated, setHydrated] = useState(false);

  useEffect(() => {
    const sync = () => {
      const state = loadAuth();
      setUser(state.user);
      setHydrated(true);
    };
    sync();
    window.addEventListener("krikbuzz-auth-change", sync);
    window.addEventListener("storage", sync);
    return () => {
      window.removeEventListener("krikbuzz-auth-change", sync);
      window.removeEventListener("storage", sync);
    };
  }, []);

  function handleLogout() {
    clearAuth();
    setUser(null);
  }

  return (
    <header className="sticky top-0 z-40 border-b border-[var(--border)] bg-[#080d0b]/92 backdrop-blur-md">
      <div className="mx-auto flex h-14 max-w-6xl items-center justify-between gap-2 px-3 sm:px-5">
        <div className="flex min-w-0 items-center gap-3">
          <Link
            href="/"
            className="flex items-center gap-2 rounded-lg px-1 py-1 text-base font-bold tracking-tight text-white transition hover:opacity-90"
          >
            <span className="flex h-7 w-7 shrink-0 items-center justify-center rounded-lg bg-emerald-500/15 text-emerald-400 ring-1 ring-emerald-500/30">
              <Radio className="h-4 w-4" aria-hidden="true" />
            </span>
            <span className="truncate">
              Krikbuzz <span className="text-emerald-400">Live</span>
            </span>
          </Link>
          {showBackToMatches && (
            <Link
              href="/"
              className="hidden rounded-md px-2.5 py-1 text-xs font-medium text-[var(--muted)] transition hover:bg-white/5 hover:text-white sm:inline-flex"
            >
              Matches
            </Link>
          )}
        </div>

        <nav aria-label="Account navigation" className="flex shrink-0 items-center gap-2">
          {!hydrated ? (
            <div className="h-8 w-20 rounded-lg bg-white/5" aria-hidden="true" />
          ) : user ? (
            <>
              <span className="inline-flex max-w-[140px] items-center gap-1.5 rounded-lg border border-[var(--border)] bg-[var(--surface)] px-2.5 py-1.5 text-xs font-medium text-emerald-100">
                <User className="h-3.5 w-3.5 shrink-0 text-emerald-400" aria-hidden="true" />
                <span className="truncate">{user.name}</span>
              </span>
              <button
                type="button"
                onClick={handleLogout}
                aria-label="Sign out"
                className="inline-flex items-center gap-1 rounded-lg border border-[var(--border)] bg-[var(--surface)] px-2.5 py-1.5 text-xs font-medium text-[var(--muted)] transition hover:border-red-500/40 hover:text-red-300"
              >
                <LogOut className="h-3.5 w-3.5" aria-hidden="true" />
                <span className="hidden sm:inline">Sign out</span>
              </button>
            </>
          ) : (
            <>
              <Link
                href="/login"
                className="rounded-lg px-2.5 py-1.5 text-xs font-medium text-[var(--muted)] transition hover:bg-white/5 hover:text-white sm:px-3"
              >
                Sign in
              </Link>
              <Link
                href="/signup"
                className="rounded-lg bg-emerald-500 px-2.5 py-1.5 text-xs font-semibold text-[#04120c] transition hover:bg-emerald-400 sm:px-3"
              >
                Sign up
              </Link>
            </>
          )}
        </nav>
      </div>
    </header>
  );
}
