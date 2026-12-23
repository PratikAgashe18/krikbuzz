"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { Activity, ArrowRight, RefreshCw, Sparkles, Trophy } from "lucide-react";
import AppHeader from "@/components/AppHeader";
import SpotlightCard from "@/components/SpotlightCard";
import { api } from "@/lib/api";

/**
 * Formats legal ball count into standard cricket overs notation (e.g. 14 -> "2.2").
 * @param {number} legalBalls
 * @returns {string}
 */
function formatOvers(legalBalls) {
  const safe = Math.max(0, Number(legalBalls) || 0);
  return `${Math.floor(safe / 6)}.${safe % 6}`;
}

export default function MatchesPage() {
  const [matches, setMatches] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");

  async function fetchMatches() {
    setError("");
    setLoading(true);
    try {
      const data = await api.getMatches();
      const list = Array.isArray(data) ? data : data?.matches || [];
      setMatches(list);
    } catch (err) {
      setError(err?.message || "Could not load matches right now.");
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    fetchMatches();
    const timer = window.setInterval(() => {
      api.getMatches()
        .then((data) => {
          const list = Array.isArray(data) ? data : data?.matches || [];
          setMatches(list);
        })
        .catch(() => {});
    }, 10000);
    return () => window.clearInterval(timer);
  }, []);

  return (
    <div className="min-h-screen bg-[var(--bg)]">
      <AppHeader />
      <main className="mx-auto max-w-6xl px-3 py-6 sm:px-5 sm:py-9">
        <section className="mb-6 flex flex-wrap items-end justify-between gap-4">
          <div>
            <p className="inline-flex items-center gap-1.5 text-xs font-semibold uppercase tracking-widest text-emerald-400">
              <span className="kb-live-dot h-2 w-2 rounded-full bg-emerald-400" aria-hidden="true" />
              Real-time cricket centre
            </p>
            <h1 className="mt-1.5 text-2xl font-bold tracking-tight text-white sm:text-3xl">
              Live Matches
            </h1>
            <p className="mt-1 max-w-xl text-sm text-[var(--muted)]">
              Ball-by-ball updates with AI commentary, over predictions, live leaderboard, moderated chat, and verified match Q&amp;A.
            </p>
          </div>
          <button
            type="button"
            onClick={fetchMatches}
            className="inline-flex items-center gap-1.5 rounded-xl border border-[var(--border)] bg-[var(--surface)] px-3 py-2 text-xs font-medium text-emerald-100 transition hover:border-emerald-500/40 hover:bg-[var(--surface-elevated)]"
          >
            <RefreshCw className={`h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`} aria-hidden="true" />
            Refresh
          </button>
        </section>

        {loading && matches.length === 0 && (
          <div className="grid gap-4 md:grid-cols-2" aria-label="Loading matches">
            {[1, 2].map((n) => (
              <div
                key={n}
                className="h-52 animate-pulse rounded-2xl border border-[var(--border)] bg-[var(--surface)] p-5"
              />
            ))}
          </div>
        )}

        {!loading && error && (
          <div
            role="alert"
            className="rounded-2xl border border-rose-500/35 bg-rose-500/10 p-5 text-sm text-rose-200"
          >
            <p className="font-semibold">Failed to load matches</p>
            <p className="mt-1 text-xs text-rose-200/80">{error}</p>
            <button
              type="button"
              onClick={fetchMatches}
              className="mt-3 rounded-lg bg-rose-500/20 px-3 py-1.5 text-xs font-semibold text-rose-100 hover:bg-rose-500/30"
            >
              Try again
            </button>
          </div>
        )}

        {!loading && !error && matches.length === 0 && (
          <div className="rounded-2xl border border-[var(--border)] bg-[var(--surface)] p-8 text-center">
            <Activity className="mx-auto h-7 w-7 text-[var(--muted)]" aria-hidden="true" />
            <p className="mt-2 text-sm font-medium text-white">No live matches right now</p>
            <p className="mt-1 text-xs text-[var(--muted)]">Check back shortly or refresh the list.</p>
          </div>
        )}

        {matches.length > 0 && (
          <div className="grid gap-4 md:grid-cols-2">
            {matches.map((m) => {
              const targetHref = m.id === "demo" ? "/matches/demo/" : `/match/?id=${encodeURIComponent(m.id)}`;
              const isLive = m.status === "LIVE";
              const inn2Started = m.innings === 2 || m.innings2Balls > 0;
              return (
                <Link key={m.id} href={targetHref} className="group block rounded-2xl">
                  <SpotlightCard
                    spotlightColor="rgba(16, 185, 129, 0.28)"
                    intensity={0.18}
                    borderGlow={0.55}
                    className="h-full rounded-2xl border border-[var(--border)] bg-[var(--surface)] p-5 transition group-hover:border-emerald-500/40"
                  >
                    <div className="flex items-center justify-between gap-2">
                      <span
                        className={`inline-flex items-center gap-1.5 rounded-full px-2.5 py-0.5 text-[11px] font-semibold uppercase tracking-wide ${
                          isLive
                            ? "border border-emerald-500/35 bg-emerald-500/15 text-emerald-300"
                            : "border border-[var(--border)] bg-white/5 text-[var(--muted)]"
                        }`}
                      >
                        {isLive && (
                          <span className="kb-live-dot h-1.5 w-1.5 rounded-full bg-emerald-400" aria-hidden="true" />
                        )}
                        {m.status}
                      </span>
                      <span className="text-[11px] font-medium text-[var(--muted)]">
                        {m.oversLimit} overs · Run #{m.runNumber}
                      </span>
                    </div>

                    <h2 className="mt-3 text-lg font-bold text-white">{m.title}</h2>

                    <div className="mt-4 space-y-2.5 rounded-xl border border-[var(--border)] bg-[#0b120f] p-3.5">
                      <div className="flex items-center justify-between gap-3">
                        <span className="truncate text-sm font-semibold text-white">{m.teamA}</span>
                        <span className="shrink-0 font-mono text-sm font-bold tabular-nums text-emerald-300">
                          {m.innings1Runs}/{m.innings1Wickets}{" "}
                          <span className="text-xs font-normal text-[var(--muted)]">
                            ({formatOvers(m.innings1Balls)})
                          </span>
                        </span>
                      </div>
                      <div className="flex items-center justify-between gap-3">
                        <span className="truncate text-sm font-semibold text-white">{m.teamB}</span>
                        <span className="shrink-0 font-mono text-sm font-bold tabular-nums text-white">
                          {inn2Started ? (
                            <>
                              {m.innings2Runs}/{m.innings2Wickets}{" "}
                              <span className="text-xs font-normal text-[var(--muted)]">
                                ({formatOvers(m.innings2Balls)})
                              </span>
                            </>
                          ) : (
                            <span className="text-xs font-normal text-[var(--muted)]">Yet to bat</span>
                          )}
                        </span>
                      </div>
                    </div>

                    <div className="mt-4 flex items-center justify-between gap-2 text-xs">
                      <span className="text-[var(--muted)]">
                        {m.target ? `Target: ${m.target}` : `Innings ${m.innings} in progress`}
                      </span>
                      <span className="inline-flex items-center gap-1 font-semibold text-emerald-400 transition group-hover:translate-x-0.5">
                        Open match centre
                        <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
                      </span>
                    </div>
                  </SpotlightCard>
                </Link>
              );
            })}
          </div>
        )}

        <section className="mt-8 grid gap-3 sm:grid-cols-3">
          <div className="rounded-xl border border-[var(--border)] bg-[var(--surface)] p-4">
            <Sparkles className="h-4 w-4 text-emerald-400" aria-hidden="true" />
            <h3 className="mt-2 text-sm font-semibold text-white">Verified AI Answers</h3>
            <p className="mt-1 text-xs text-[var(--muted)]">
              Ask about scores, top scorers, or last over — every number is computed from stored balls.
            </p>
          </div>
          <div className="rounded-xl border border-[var(--border)] bg-[var(--surface)] p-4">
            <Trophy className="h-4 w-4 text-amber-400" aria-hidden="true" />
            <h3 className="mt-2 text-sm font-semibold text-white">Next-Over Predictions</h3>
            <p className="mt-1 text-xs text-[var(--muted)]">
              Pick 0–5, 6–10, or 11+ runs before the over starts and earn live leaderboard points.
            </p>
          </div>
          <div className="rounded-xl border border-[var(--border)] bg-[var(--surface)] p-4">
            <Activity className="h-4 w-4 text-sky-400" aria-hidden="true" />
            <h3 className="mt-2 text-sm font-semibold text-white">Zero-Gap Replay</h3>
            <p className="mt-1 text-xs text-[var(--muted)]">
              Automatic WebSocket reconnect with exponential backoff replays every missed delivery.
            </p>
          </div>
        </section>
      </main>
    </div>
  );
}
