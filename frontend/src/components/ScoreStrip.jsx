"use client";

import Link from "next/link";
import { useRef } from "react";
import { ChevronLeft, ChevronRight, Sparkles } from "lucide-react";
import { extractTeams, formatIstTime, formatOvers } from "@/lib/utils";

/**
 * Horizontally scrolling top score strip.
 * Always leads with the simulated demo match, followed by real CricketData.org fixtures
 * when available (never invents matches when unconfigured or failing).
 *
 * @param {{
 *   demoMatch: import("@/lib/types").MatchSummaryDto|null,
 *   realFeed: any,
 *   realLoading: boolean
 * }} props
 */
export default function ScoreStrip({ demoMatch, realFeed, realLoading }) {
  const scrollerRef = useRef(null);

  const realItems = [
    ...(Array.isArray(realFeed?.live) ? realFeed.live : []),
    ...(Array.isArray(realFeed?.upcoming) ? realFeed.upcoming : []),
    ...(Array.isArray(realFeed?.results) ? realFeed.results : [])
  ];

  // Fallback for older API payloads that only populated `matches`.
  const fallbackItems =
    realItems.length === 0 && Array.isArray(realFeed?.matches) ? realFeed.matches : realItems;

  const stripMatches = fallbackItems.slice(0, 12);

  function scrollStrip(direction) {
    const el = scrollerRef.current;
    if (!el) return;
    el.scrollBy({ left: direction * 260, behavior: "smooth" });
  }

  return (
    <section
      aria-label="Score strip"
      className="border-b border-[var(--border)] bg-[#0b120f]/95"
    >
      <div className="relative mx-auto max-w-6xl px-3 py-2.5 sm:px-5">
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => scrollStrip(-1)}
            aria-label="Scroll score strip left"
            className="hidden h-8 w-8 shrink-0 items-center justify-center rounded-full border border-[var(--border)] bg-[var(--surface)] text-[var(--muted)] transition hover:border-emerald-500/40 hover:text-white md:inline-flex"
          >
            <ChevronLeft className="h-4 w-4" aria-hidden="true" />
          </button>

          <div
            ref={scrollerRef}
            className="kb-scroll flex min-w-0 flex-1 snap-x snap-mandatory gap-2.5 overflow-x-auto pb-1 pt-0.5"
          >
            {/* Demo simulated match chip — always available */}
            <Link
              href="/matches/demo/"
              className="group flex w-[236px] shrink-0 snap-start flex-col justify-between rounded-xl border border-amber-400/35 bg-[linear-gradient(135deg,rgba(251,191,36,0.12),rgba(15,23,20,0.96))] px-3 py-2.5 transition hover:border-amber-300/60"
            >
              <div className="flex items-center justify-between gap-2">
                <span className="inline-flex items-center gap-1 rounded-full bg-amber-400/15 px-2 py-0.5 text-[10px] font-bold uppercase tracking-wider text-amber-300 ring-1 ring-amber-400/30">
                  <Sparkles className="h-2.5 w-2.5" aria-hidden="true" />
                  Simulated
                </span>
                <span className="inline-flex items-center gap-1 text-[10px] font-semibold uppercase tracking-wide text-emerald-300">
                  <span className="kb-live-dot h-1.5 w-1.5 rounded-full bg-emerald-400" aria-hidden="true" />
                  {demoMatch?.status || "Demo"}
                </span>
              </div>

              {demoMatch ? (
                <div className="mt-2 space-y-1 text-xs">
                  <div className="flex items-center justify-between gap-2">
                    <span className="truncate font-semibold text-white">{demoMatch.teamA}</span>
                    <span className="shrink-0 font-mono font-bold tabular-nums text-emerald-300">
                      {demoMatch.innings1Runs}/{demoMatch.innings1Wickets}{" "}
                      <span className="text-[10px] font-normal text-[var(--muted)]">
                        ({formatOvers(demoMatch.innings1Balls)})
                      </span>
                    </span>
                  </div>
                  <div className="flex items-center justify-between gap-2">
                    <span className="truncate font-semibold text-white">{demoMatch.teamB}</span>
                    <span className="shrink-0 font-mono font-bold tabular-nums text-white">
                      {demoMatch.innings === 2 || demoMatch.innings2Balls > 0 ? (
                        <>
                          {demoMatch.innings2Runs}/{demoMatch.innings2Wickets}{" "}
                          <span className="text-[10px] font-normal text-[var(--muted)]">
                            ({formatOvers(demoMatch.innings2Balls)})
                          </span>
                        </>
                      ) : (
                        <span className="text-[10px] font-normal text-[var(--muted)]">Yet to bat</span>
                      )}
                    </span>
                  </div>
                </div>
              ) : (
                <p className="mt-2 text-xs text-[var(--muted)]">Open simulated match centre</p>
              )}
            </Link>

            {/* Real match chips from CricketData.org */}
            {stripMatches.map((match) => {
              const teams = extractTeams(match);
              const state = match.state || (match.live ? "LIVE" : "UPCOMING");
              const badgeClass =
                state === "LIVE"
                  ? "bg-rose-500/15 text-rose-300 ring-rose-500/30"
                  : state === "RESULT"
                    ? "bg-emerald-500/15 text-emerald-300 ring-emerald-500/30"
                    : "bg-sky-500/15 text-sky-300 ring-sky-500/30";
              const label = match.matchType ? `${state} · ${match.matchType.toUpperCase()}` : state;
              const firstScore = match.scores?.[0];
              const secondScore = match.scores?.[1];

              return (
                <a
                  key={match.id || match.name}
                  href="#world-cricket"
                  className="flex w-[228px] shrink-0 snap-start flex-col justify-between rounded-xl border border-[var(--border)] bg-[var(--surface)] px-3 py-2.5 transition hover:border-emerald-500/40"
                >
                  <div className="flex items-center justify-between gap-2">
                    <span
                      className={`inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-[10px] font-bold uppercase tracking-wide ring-1 ${badgeClass}`}
                    >
                      {state === "LIVE" && (
                        <span className="kb-live-dot h-1.5 w-1.5 rounded-full bg-rose-400" aria-hidden="true" />
                      )}
                      {label}
                    </span>
                    <span className="truncate text-[10px] text-[var(--muted)]">
                      {state === "UPCOMING" ? formatIstTime(match.startTimeUtc, match.startTimeIst).split(",")[0] : ""}
                    </span>
                  </div>

                  <div className="mt-2 space-y-1 text-xs">
                    {teams.length >= 2 ? (
                      <>
                        <div className="flex items-center justify-between gap-2">
                          <span className="truncate font-medium text-white">{teams[0]}</span>
                          <span className="shrink-0 font-mono text-[11px] tabular-nums text-emerald-200">
                            {firstScore ? `${firstScore.runs}/${firstScore.wickets}` : "—"}
                          </span>
                        </div>
                        <div className="flex items-center justify-between gap-2">
                          <span className="truncate font-medium text-white">{teams[1]}</span>
                          <span className="shrink-0 font-mono text-[11px] tabular-nums text-white">
                            {secondScore ? `${secondScore.runs}/${secondScore.wickets}` : "—"}
                          </span>
                        </div>
                      </>
                    ) : (
                      <p className="line-clamp-2 font-medium text-white">{match.name}</p>
                    )}
                  </div>
                </a>
              );
            })}

            {/* Honest placeholder while loading or when external feed has no matches */}
            {realLoading && stripMatches.length === 0 && (
              <div
                aria-hidden="true"
                className="h-[82px] w-[228px] shrink-0 animate-pulse rounded-xl border border-[var(--border)] bg-[var(--surface)]"
              />
            )}

            {!realLoading && stripMatches.length === 0 && (
              <a
                href="#world-cricket"
                className="flex w-[228px] shrink-0 snap-start flex-col justify-center rounded-xl border border-dashed border-[var(--border-strong)] bg-[var(--surface)]/60 px-3 py-2.5 text-xs transition hover:border-emerald-500/40"
              >
                <p className="font-semibold text-white">World cricket feed</p>
                <p className="mt-0.5 text-[11px] text-[var(--muted)]">
                  {realFeed?.configured === false
                    ? "Connect CRICKET_API_KEY to show live fixtures."
                    : realFeed?.error
                      ? "External feed unavailable. View details below."
                      : "No real matches listed right now."}
                </p>
              </a>
            )}
          </div>

          <button
            type="button"
            onClick={() => scrollStrip(1)}
            aria-label="Scroll score strip right"
            className="hidden h-8 w-8 shrink-0 items-center justify-center rounded-full border border-[var(--border)] bg-[var(--surface)] text-[var(--muted)] transition hover:border-emerald-500/40 hover:text-white md:inline-flex"
          >
            <ChevronRight className="h-4 w-4" aria-hidden="true" />
          </button>
        </div>
      </div>
    </section>
  );
}
