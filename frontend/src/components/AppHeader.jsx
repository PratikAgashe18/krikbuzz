"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { LogOut, User } from "lucide-react";
import BrandMark from "@/components/BrandMark";
import ThemeToggle from "@/components/ThemeToggle";
import { clearAuth, loadAuth } from "@/lib/auth";

/**
 * Persistent top navigation bar displaying auth status, theme toggle, and original brand mark.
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
    <header className="sticky top-0 z-40 border-b border-[var(--border)] bg-[var(--header-bg)] backdrop-blur-md">
      <div className="mx-auto flex h-14 max-w-6xl items-center justify-between gap-2 px-3 sm:px-5">
        <div className="flex min-w-0 items-center gap-3">
          <Link
            href="/"
            className="flex min-w-0 items-center gap-2 rounded-lg px-1 py-1 text-base font-bold tracking-tight text-[var(--text)] transition hover:opacity-90"
          >
            <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-xl bg-[var(--primary-soft)] text-[var(--primary-text)] ring-1 ring-[var(--primary-border)]">
              <BrandMark className="h-5 w-5" />
            </span>
            <span className="truncate whitespace-nowrap text-[15px] sm:text-base">
              Krikbuzz <span className="text-[var(--primary-text)]">Live</span>
            </span>
          </Link>
          {showBackToMatches ? (
            <Link
              href="/"
              className="hidden rounded-md px-2.5 py-1 text-xs font-medium text-[var(--muted)] transition hover:bg-[var(--surface-sunken)] hover:text-[var(--text)] sm:inline-flex"
            >
              Home
            </Link>
          ) : (
            <Link
              href="/matches/demo/"
              className="hidden rounded-md px-2.5 py-1 text-xs font-medium text-[var(--muted)] transition hover:bg-[var(--surface-sunken)] hover:text-[var(--text)] md:inline-flex"
            >
              Demo Match
            </Link>
          )}
        </div>

        <nav aria-label="Account navigation" className="flex shrink-0 items-center gap-1.5 sm:gap-2">
          <ThemeToggle />
          {!hydrated ? (
            <div className="h-8 w-20 rounded-lg bg-[var(--surface-sunken)]" aria-hidden="true" />
          ) : user ? (
            <>
              <span className="inline-flex max-w-[96px] items-center gap-1.5 rounded-lg border border-[var(--border)] bg-[var(--surface)] px-2 py-1.5 text-xs font-medium text-[var(--text)] sm:max-w-[160px] sm:px-2.5">
                <User className="h-3.5 w-3.5 shrink-0 text-[var(--primary-text)]" aria-hidden="true" />
                <span className="truncate">{user.name}</span>
              </span>
              <button
                type="button"
                onClick={handleLogout}
                aria-label="Sign out"
                className="inline-flex items-center gap-1 rounded-lg border border-[var(--border)] bg-[var(--surface)] px-2 py-1.5 text-xs font-medium text-[var(--muted)] transition hover:border-[var(--live-border)] hover:text-[var(--live-text)] sm:px-2.5"
              >
                <LogOut className="h-3.5 w-3.5" aria-hidden="true" />
                <span className="hidden sm:inline">Sign out</span>
              </button>
            </>
          ) : (
            <>
              <Link
                href="/login"
                className="whitespace-nowrap rounded-lg px-2 py-1.5 text-xs font-medium text-[var(--muted)] transition hover:bg-[var(--surface-sunken)] hover:text-[var(--text)] sm:px-3"
              >
                Sign in
              </Link>
              <Link
                href="/signup"
                className="whitespace-nowrap rounded-lg bg-[var(--primary)] px-2.5 py-1.5 text-xs font-semibold text-[var(--on-primary)] transition hover:bg-[var(--primary-hover)] sm:px-3"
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
