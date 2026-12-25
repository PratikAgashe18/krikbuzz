"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { Activity, ArrowRight, Bot, MessageSquare, Sparkles, Trophy } from "lucide-react";
import AppHeader from "@/components/AppHeader";
import HomeLeaderboardCard from "@/components/HomeLeaderboardCard";
import RealMatches from "@/components/RealMatches";
import ScoreStrip from "@/components/ScoreStrip";
import SpotlightCard from "@/components/SpotlightCard";
import { api } from "@/lib/api";
import { formatOvers, teamMonogram } from "@/lib/utils";

/**
 * Home page for Krikbuzz Live:
 * 1. Horizontally scrolling score strip at the top
 * 2. Featured simulated demo match card (independent of external API failures)
 * 3. Two-column desktop / single-column mobile layout: tabbed real matches + demo leaderboard
 */
export default function HomePage() {
  const [matches, setMatches] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");

  const [realFeed, setRealFeed] = useState(null);
  const [realLoading, setRealLoading] = useState(true);
  const [realError, setRealError] = useState("");

  const fetchMatches = useCallback(async () => {
    setError("");
    setLoading(true);
    try {
      const data = await api.getMatches();
      const list = Array.isArray(data) ? data : data?.matches || [];
      setMatches(list);
    } catch (err) {
      setError(err?.message || "Could not load the simulated match right now.");
    } finally {
      setLoading(false);
    }
  }, []);

  const fetchRealMatches = useCallback(async () => {
    setRealError("");
    setRealLoading(true);
    try {
      const data = await api.getExternalMatches();
      setRealFeed(data);
    } catch (err) {
      setRealError(err?.message || "Could not reach the real matches endpoint.");
    } finally {
      setRealLoading(false);
    }
  }, []);

  useEffect(() => {
    fetchMatches();
    fetchRealMatches();
    const timer = window.setInterval(() => {
      api.getMatches()
        .then((data) => {
          const list = Array.isArray(data) ? data : data?.matches || [];
          setMatches(list);
        })
        .catch(() => {});
    }, 10000);
    return () => window.clearInterval(timer);
  }, [fetchMatches, fetchRealMatches]);

  const demoMatch = matches.find((m) => m.id === "demo") || matches[0] || null;
  const otherMatches = demoMatch ? matches.filter((m) => m.id !== demoMatch.id) : [];

  return (
    <div className="min-h-screen bg-[var(--bg)] text-[var(--text)]">
      <a
        href="#main-content"
        className="sr-only z-50 rounded-lg bg-[var(--primary)] px-3 py-2 text-xs font-semibold text-[var(--on-primary)] focus:not-sr-only focus:fixed focus:left-3 focus:top-3"
      >
        Skip to main content
      </a>

      <AppHeader />
      <ScoreStrip demoMatch={demoMatch} realFeed={realFeed} realLoading={realLoading} />

      <main id="main-content" className="mx-auto max-w-6xl px-3 py-5 sm:px-5 sm:py-8">
        {/* Hero section — Featured Simulated Demo Match */}
        <section aria-labelledby="featured-demo-heading">
          {loading && !demoMatch ? (
            <div
              aria-label="Loading simulated demo match"
              className="h-64 animate-pulse rounded-3xl border border-[var(--border)] bg-[var(--surface)]"
            />
          ) : error && !demoMatch ? (
            <div
              role="alert"
              className="rounded-3xl border border-[var(--live-border)] bg-[var(--live-soft)] p-6 text-sm text-[var(--live-text)]"
            >
              <p className="font-semibold">Simulated match unavailable</p>
              <p className="mt-1 text-xs opacity-90">{error}</p>
              <button
                type="button"
                onClick={fetchMatches}
                className="mt-3 rounded-lg border border-[var(--live-border)] bg-[var(--surface)] px-3 py-1.5 text-xs font-semibold text-[var(--live-text)] hover:opacity-90"
              >
                Retry
              </button>
            </div>
          ) : demoMatch ? (
            <SpotlightCard
              spotlightColor="var(--spotlight)"
              intensity={0.9}
              borderGlow={0.65}
              style={{ "--spotlight-card-surface": "transparent", backgroundImage: "var(--hero-bg)" }}
              className="rounded-3xl border border-[var(--border)] p-5 sm:p-7"
            >
              <div className="flex flex-wrap items-center justify-between gap-2.5">
                <div className="flex flex-wrap items-center gap-2">
                  <span className="inline-flex items-center gap-1.5 rounded-full border border-[var(--amber-border)] bg-[var(--amber-soft)] px-2.5 py-1 text-[11px] font-bold uppercase tracking-wider text-[var(--amber-text)]">
                    <Sparkles className="h-3.5 w-3.5" aria-hidden="true" />
                    Simulated Match
                  </span>
                  <span className="inline-flex items-center gap-1.5 rounded-full border border-[var(--live-border)] bg-[var(--live-soft)] px-2.5 py-1 text-[11px] font-semibold uppercase tracking-wide text-[var(--live-text)]">
                    {demoMatch.status === "LIVE" && (
                      <span className="kb-live-dot h-2 w-2 rounded-full bg-[var(--live)]" aria-hidden="true" />
                    )}
                    {demoMatch.status}
                  </span>
                </div>
                <span className="text-xs font-medium text-[var(--muted)]">
                  {demoMatch.oversLimit} overs · Demo run #{demoMatch.runNumber}
                </span>
              </div>

              <div className="mt-5 grid gap-6 lg:grid-cols-[minmax(0,1fr)_auto] lg:items-center">
                <div className="min-w-0">
                  <h1
                    id="featured-demo-heading"
                    className="text-2xl font-extrabold tracking-tight text-[var(--text)] sm:text-3xl"
                  >
                    {demoMatch.title}
                  </h1>
                  <p className="mt-1.5 max-w-2xl text-xs leading-relaxed text-[var(--muted)] sm:text-sm">
                    Automated ball-by-ball simulation running continuously in our stadium engine — always live even if external cricket APIs are offline or unconfigured.
                  </p>

                  {/* Two-team scoreboard */}
                  <div className="mt-5 grid gap-3 sm:grid-cols-2">
                    <div className="flex min-w-0 items-center justify-between gap-3 rounded-2xl border border-[var(--border)] bg-[var(--surface-sunken)] px-4 py-3.5">
                      <div className="flex min-w-0 items-center gap-3">
                        <span
                          aria-hidden="true"
                          className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-[var(--primary-soft)] font-mono text-xs font-extrabold text-[var(--primary-text)] ring-1 ring-[var(--primary-border)]"
                        >
                          {teamMonogram(demoMatch.teamA)}
                        </span>
                        <span className="truncate text-sm font-bold text-[var(--text)] sm:text-base">
                          {demoMatch.teamA}
                        </span>
                      </div>
                      <div className="shrink-0 text-right font-mono tabular-nums">
                        <p className="text-lg font-extrabold text-[var(--primary-text)] sm:text-xl">
                          {demoMatch.innings1Runs}/{demoMatch.innings1Wickets}
                        </p>
                        <p className="text-[11px] text-[var(--muted)]">
                          {formatOvers(demoMatch.innings1Balls)} ov
                        </p>
                      </div>
                    </div>

                    <div className="flex min-w-0 items-center justify-between gap-3 rounded-2xl border border-[var(--border)] bg-[var(--surface-sunken)] px-4 py-3.5">
                      <div className="flex min-w-0 items-center gap-3">
                        <span
                          aria-hidden="true"
                          className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-[var(--amber-soft)] font-mono text-xs font-extrabold text-[var(--amber-text)] ring-1 ring-[var(--amber-border)]"
                        >
                          {teamMonogram(demoMatch.teamB)}
                        </span>
                        <span className="truncate text-sm font-bold text-[var(--text)] sm:text-base">
                          {demoMatch.teamB}
                        </span>
                      </div>
                      <div className="shrink-0 text-right font-mono tabular-nums">
                        {demoMatch.innings === 2 || demoMatch.innings2Balls > 0 ? (
                          <>
                            <p className="text-lg font-extrabold text-[var(--text)] sm:text-xl">
                              {demoMatch.innings2Runs}/{demoMatch.innings2Wickets}
                            </p>
                            <p className="text-[11px] text-[var(--muted)]">
                              {formatOvers(demoMatch.innings2Balls)} ov
                            </p>
                          </>
                        ) : (
                          <p className="text-xs font-normal text-[var(--muted)]">Yet to bat</p>
                        )}
                      </div>
                    </div>
                  </div>

                  {/* Feature badges */}
                  <div className="mt-4 flex flex-wrap items-center gap-x-4 gap-y-2 text-[11px] font-medium text-[var(--muted)]">
                    <span className="inline-flex items-center gap-1.5">
                      <Bot className="h-3.5 w-3.5 text-[var(--six-text)]" aria-hidden="true" />
                      AI commentary &amp; Ask the Match
                    </span>
                    <span className="inline-flex items-center gap-1.5">
                      <Trophy className="h-3.5 w-3.5 text-[var(--amber-text)]" aria-hidden="true" />
                      Over predictions
                    </span>
                    <span className="inline-flex items-center gap-1.5">
                      <MessageSquare className="h-3.5 w-3.5 text-[var(--four-text)]" aria-hidden="true" />
                      Moderated fan chat
                    </span>
                  </div>
                </div>

                <div className="flex flex-col items-stretch gap-2 sm:flex-row lg:flex-col lg:items-end">
                  <div className="rounded-xl border border-[var(--border)] bg-[var(--surface-sunken)] px-3.5 py-2 text-center text-xs font-medium text-[var(--text)] lg:text-right">
                    {demoMatch.target
                      ? `Target: ${demoMatch.target} runs`
                      : `Innings ${demoMatch.innings} in progress`}
                  </div>
                  <Link
                    href={demoMatch.id === "demo" ? "/matches/demo/" : `/match/?id=${encodeURIComponent(demoMatch.id)}`}
                    className="inline-flex items-center justify-center gap-2 rounded-xl bg-[var(--primary)] px-5 py-3 text-sm font-bold text-[var(--on-primary)] transition hover:bg-[var(--primary-hover)]"
                  >
                    Enter match centre
                    <ArrowRight className="h-4 w-4" aria-hidden="true" />
                  </Link>
                </div>
              </div>
            </SpotlightCard>
          ) : (
            <div className="rounded-3xl border border-[var(--border)] bg-[var(--surface)] px-5 py-8 text-center">
              <Activity className="mx-auto h-7 w-7 text-[var(--muted)]" aria-hidden="true" />
              <h1 id="featured-demo-heading" className="mt-2 text-lg font-bold text-[var(--text)]">
                No simulated match available
              </h1>
              <p className="mt-1 text-xs text-[var(--muted)]">Check back shortly or refresh the page.</p>
            </div>
          )}
        </section>

        {/* Additional internal matches if any exist beyond the demo match */}
        {otherMatches.length > 0 && (
          <section aria-label="Additional match centres" className="mt-6 grid gap-3 sm:grid-cols-2">
            {otherMatches.map((m) => (
              <Link
                key={m.id}
                href={`/match/?id=${encodeURIComponent(m.id)}`}
                className="flex items-center justify-between gap-3 rounded-2xl border border-[var(--border)] bg-[var(--surface)] p-4 transition hover:border-[var(--primary-border)]"
              >
                <div className="min-w-0">
                  <p className="truncate text-sm font-bold text-[var(--text)]">{m.title}</p>
                  <p className="mt-0.5 text-xs text-[var(--muted)]">
                    {m.status} · {m.oversLimit} overs
                  </p>
                </div>
                <ArrowRight className="h-4 w-4 shrink-0 text-[var(--primary-text)]" aria-hidden="true" />
              </Link>
            ))}
          </section>
        )}

        {/* Two columns on desktop, single column on mobile */}
        <div className="mt-8 grid grid-cols-1 gap-7 lg:grid-cols-[minmax(0,1fr)_340px] lg:gap-8">
          <RealMatches
            feed={realFeed}
            loading={realLoading}
            fetchError={realError}
            onRetry={fetchRealMatches}
          />
          <HomeLeaderboardCard />
        </div>
      </main>

      <footer className="mt-10 border-t border-[var(--border)] bg-[var(--surface)]">
        <div className="mx-auto flex max-w-6xl flex-wrap items-center justify-between gap-2 px-3 py-5 text-xs text-[var(--muted)] sm:px-5">
          <p className="font-medium text-[var(--text)]">Krikbuzz Live — original real-time cricket centre</p>
          <p>Demo match is simulated locally · World scores via CricketData.org</p>
        </div>
      </footer>
    </div>
  );
}
