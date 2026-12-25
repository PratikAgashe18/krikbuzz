"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { ArrowRight, RefreshCw, Sparkles } from "lucide-react";
import LeaderboardPanel from "@/components/LeaderboardPanel";
import { api } from "@/lib/api";
import { loadAuth } from "@/lib/auth";

/**
 * Sidebar card on the home page displaying the simulated demo match's prediction leaderboard.
 * Works independently of the external CricketData.org feed.
 */
export default function HomeLeaderboardCard() {
  const [entries, setEntries] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [currentUserId, setCurrentUserId] = useState(null);

  useEffect(() => {
    const syncAuth = () => setCurrentUserId(loadAuth().user?.id || null);
    syncAuth();
    window.addEventListener("krikbuzz-auth-change", syncAuth);
    window.addEventListener("storage", syncAuth);
    return () => {
      window.removeEventListener("krikbuzz-auth-change", syncAuth);
      window.removeEventListener("storage", syncAuth);
    };
  }, []);

  const fetchLeaderboard = useCallback(async () => {
    setError("");
    try {
      const data = await api.getLeaderboard("demo");
      setEntries(Array.isArray(data?.entries) ? data.entries : []);
    } catch (err) {
      setError(err?.message || "Could not load leaderboard.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    fetchLeaderboard();
    const timer = window.setInterval(() => {
      api.getLeaderboard("demo")
        .then((data) => setEntries(Array.isArray(data?.entries) ? data.entries : []))
        .catch(() => {});
    }, 15000);
    return () => window.clearInterval(timer);
  }, [fetchLeaderboard]);

  return (
    <aside aria-labelledby="demo-leaderboard-heading" className="min-w-0 lg:sticky lg:top-20 lg:self-start">
      <div className="mb-2.5 flex items-center justify-between gap-2">
        <div className="min-w-0">
          <p className="inline-flex items-center gap-1 text-[11px] font-semibold uppercase tracking-widest text-amber-300">
            <Sparkles className="h-3 w-3" aria-hidden="true" />
            Simulated Match
          </p>
          <h2 id="demo-leaderboard-heading" className="mt-0.5 text-lg font-bold text-white">
            Demo Leaderboard
          </h2>
        </div>
        <button
          type="button"
          onClick={fetchLeaderboard}
          aria-label="Refresh demo leaderboard"
          className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-lg border border-[var(--border)] bg-[var(--surface)] text-[var(--muted)] transition hover:border-emerald-500/40 hover:text-white"
        >
          <RefreshCw className={`h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`} aria-hidden="true" />
        </button>
      </div>

      {loading && entries.length === 0 ? (
        <div
          aria-label="Loading demo leaderboard"
          className="h-56 animate-pulse rounded-2xl border border-[var(--border)] bg-[var(--surface)]"
        />
      ) : error && entries.length === 0 ? (
        <div
          role="alert"
          className="rounded-2xl border border-rose-500/35 bg-rose-500/10 p-4 text-xs text-rose-100"
        >
          <p className="font-semibold">Leaderboard unavailable</p>
          <p className="mt-1 text-rose-100/80">{error}</p>
          <button
            type="button"
            onClick={fetchLeaderboard}
            className="mt-3 rounded-lg bg-rose-500/20 px-3 py-1.5 font-semibold text-rose-50 hover:bg-rose-500/30"
          >
            Retry
          </button>
        </div>
      ) : (
        <LeaderboardPanel entries={entries} currentUserId={currentUserId} visible={true} />
      )}

      <div className="mt-3 rounded-2xl border border-[var(--border)] bg-[var(--surface)] p-4">
        <p className="text-xs leading-relaxed text-[var(--muted)]">
          Scores are earned from over predictions in the simulated demo match only. No emails or real-money wagers are used.
        </p>
        <Link
          href="/matches/demo/"
          className="mt-3 inline-flex w-full items-center justify-center gap-1.5 rounded-xl bg-emerald-500/15 px-3 py-2 text-xs font-semibold text-emerald-300 ring-1 ring-emerald-500/35 transition hover:bg-emerald-500/25"
        >
          Call the next over
          <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
        </Link>
      </div>
    </aside>
  );
}
