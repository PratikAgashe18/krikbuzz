"use client";

import Link from "next/link";
import { useRef } from "react";
import { ChevronLeft, ChevronRight, Sparkles } from "lucide-react";
import TeamBadge from "@/components/TeamBadge";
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
      className="border-b border-[var(--border)] bg-[var(--surface-sunken)]"
    >
      <div className="relative mx-auto max-w-6xl px-3 py-2.5 sm:px-5">
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => scrollStrip(-1)}
            aria-label="Scroll score strip left"
            className="hidden h-8 w-8 shrink-0 items-center justify-center rounded-full border border-[var(--border)] bg-[var(--surface)] text-[var(--muted)] transition hover:border-[var(--primary-border)] hover:text-[var(--text)] md:inline-flex"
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
              style={{ backgroundImage: "var(--sim-chip-bg)" }}
              className="group flex w-[236px] shrink-0 snap-start flex-col justify-between rounded-xl border border-[var(--amber-border)] px-3 py-2.5 transition hover:border-[var(--amber)]"
            >
              <div className="flex items-center justify-between gap-2">
                <span className="inline-flex items-center gap-1 rounded-full bg-[var(--amber-soft)] px-2 py-0.5 text-[10px] font-bold uppercase tracking-wider text-[var(--amber-text)] ring-1 ring-[var(--amber-border)]">
                  <Sparkles className="h-2.5 w-2.5" aria-hidden="true" />
                  Simulated match
                </span>
                <span className="inline-flex items-center gap-1 text-[10px] font-semibold uppercase tracking-wide text-[var(--live-text)]">
                  <span className="kb-live-dot h-1.5 w-1.5 rounded-full bg-[var(--live)]" aria-hidden="true" />
                  {demoMatch?.status || "Demo"}
                </span>
              </div>

              {demoMatch ? (
                <div className="mt-2 space-y-1 text-xs">
                  <div className="flex items-center justify-between gap-2">
                    <span className="flex min-w-0 items-center gap-1.5">
                      <TeamBadge name={demoMatch.teamA} size="xs" />
                      <span className="truncate font-semibold text-[var(--text)]">{demoMatch.teamA}</span>
                    </span>
                    <span className="shrink-0 font-mono font-bold tabular-nums text-[var(--primary-text)]">
                      {demoMatch.innings1Runs}/{demoMatch.innings1Wickets}{" "}
                      <span className="text-[10px] font-normal text-[var(--muted)]">
                        ({formatOvers(demoMatch.innings1Balls)})
                      </span>
                    </span>
                  </div>
                  <div className="flex items-center justify-between gap-2">
                    <span className="flex min-w-0 items-center gap-1.5">
                      <TeamBadge name={demoMatch.teamB} size="xs" />
                      <span className="truncate font-semibold text-[var(--text)]">{demoMatch.teamB}</span>
                    </span>
                    <span className="shrink-0 font-mono font-bold tabular-nums text-[var(--text)]">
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
                  ? "bg-[var(--live-soft)] text-[var(--live-text)] ring-[var(--live-border)]"
                  : state === "RESULT"
                    ? "bg-[var(--success-soft)] text-[var(--success-text)] ring-[var(--success-border)]"
                    : "bg-[var(--primary-soft)] text-[var(--primary-text)] ring-[var(--primary-border)]";
              const label = match.matchType ? `${state} · ${match.matchType.toUpperCase()}` : state;
              const firstScore = match.scores?.[0];
              const secondScore = match.scores?.[1];

              return (
                <a
                  key={match.id || match.name}
                  href="#world-cricket"
                  className="flex w-[228px] shrink-0 snap-start flex-col justify-between rounded-xl border border-[var(--border)] bg-[var(--surface)] px-3 py-2.5 transition hover:border-[var(--primary-border)]"
                >
                  <div className="flex items-center justify-between gap-2">
                    <span
                      className={`inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-[10px] font-bold uppercase tracking-wide ring-1 ${badgeClass}`}
                    >
                      {state === "LIVE" && (
                        <span className="kb-live-dot h-1.5 w-1.5 rounded-full bg-[var(--live)]" aria-hidden="true" />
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
                          <span className="truncate font-medium text-[var(--text)]">{teams[0]}</span>
                          <span className="shrink-0 font-mono text-[11px] font-semibold tabular-nums text-[var(--primary-text)]">
                            {firstScore ? `${firstScore.runs}/${firstScore.wickets}` : "—"}
                          </span>
                        </div>
                        <div className="flex items-center justify-between gap-2">
                          <span className="truncate font-medium text-[var(--text)]">{teams[1]}</span>
                          <span className="shrink-0 font-mono text-[11px] font-semibold tabular-nums text-[var(--text)]">
                            {secondScore ? `${secondScore.runs}/${secondScore.wickets}` : "—"}
                          </span>
                        </div>
                      </>
                    ) : (
                      <p className="line-clamp-2 font-medium text-[var(--text)]">{match.name}</p>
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
                className="flex w-[228px] shrink-0 snap-start flex-col justify-center rounded-xl border border-dashed border-[var(--border-strong)] bg-[var(--surface)] px-3 py-2.5 text-xs transition hover:border-[var(--primary-border)]"
              >
                <p className="font-semibold text-[var(--text)]">Live scores</p>
                <p className="mt-0.5 text-[11px] text-[var(--muted)]">
                  {realFeed?.configured === false || realFeed?.error
                    ? "Live scores are unavailable right now"
                    : "No matches listed right now."}
                </p>
              </a>
            )}
          </div>

          <button
            type="button"
            onClick={() => scrollStrip(1)}
            aria-label="Scroll score strip right"
            className="hidden h-8 w-8 shrink-0 items-center justify-center rounded-full border border-[var(--border)] bg-[var(--surface)] text-[var(--muted)] transition hover:border-[var(--primary-border)] hover:text-[var(--text)] md:inline-flex"
          >
            <ChevronRight className="h-4 w-4" aria-hidden="true" />
          </button>
        </div>
      </div>
    </section>
  );
}
