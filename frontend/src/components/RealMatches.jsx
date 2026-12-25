"use client";

import { useEffect, useRef, useState } from "react";
import { AlertTriangle, CalendarClock, Clock, Globe2, MapPin, RefreshCw, Trophy } from "lucide-react";
import { extractTeams, formatIstClock, formatIstTime, teamMonogram } from "@/lib/utils";

const TABS = [
  { id: "live", label: "Live" },
  { id: "upcoming", label: "Upcoming" },
  { id: "results", label: "Results" }
];

const EMPTY_COPY = {
  live: "No live real-world matches right now. Try Upcoming or Results, or follow the simulated match above.",
  upcoming: "No upcoming fixtures returned by CricketData.org right now.",
  results: "No recently completed matches returned by CricketData.org right now."
};

function categorizeFeed(feed) {
  if (!feed) return { live: [], upcoming: [], results: [] };
  if (Array.isArray(feed.live) || Array.isArray(feed.upcoming) || Array.isArray(feed.results)) {
    return {
      live: Array.isArray(feed.live) ? feed.live : [],
      upcoming: Array.isArray(feed.upcoming) ? feed.upcoming : [],
      results: Array.isArray(feed.results) ? feed.results : []
    };
  }
  const all = Array.isArray(feed.matches) ? feed.matches : [];
  return {
    live: all.filter((m) => m.live || m.state === "LIVE"),
    upcoming: all.filter((m) => m.state === "UPCOMING"),
    results: all.filter((m) => m.state === "RESULT")
  };
}

/**
 * Tabbed real-world cricket matches section backed exclusively by CricketData.org
 * via GET /api/external/matches. Never invents matches.
 *
 * @param {{
 *   feed: any,
 *   loading: boolean,
 *   fetchError: string,
 *   onRetry: () => void
 * }} props
 */
export default function RealMatches({ feed, loading, fetchError, onRetry }) {
  const [activeTab, setActiveTab] = useState("live");
  const userPickedTabRef = useRef(false);
  const tabRefs = useRef({});

  const buckets = categorizeFeed(feed);

  useEffect(() => {
    if (!feed || userPickedTabRef.current) return;
    if (buckets.live.length > 0) setActiveTab("live");
    else if (buckets.upcoming.length > 0) setActiveTab("upcoming");
    else if (buckets.results.length > 0) setActiveTab("results");
    else setActiveTab("live");
  }, [feed, buckets.live.length, buckets.upcoming.length, buckets.results.length]);

  function selectTab(id) {
    userPickedTabRef.current = true;
    setActiveTab(id);
  }

  function handleTabKeyDown(event, index) {
    let nextIndex = null;
    if (event.key === "ArrowRight") nextIndex = (index + 1) % TABS.length;
    else if (event.key === "ArrowLeft") nextIndex = (index - 1 + TABS.length) % TABS.length;
    else if (event.key === "Home") nextIndex = 0;
    else if (event.key === "End") nextIndex = TABS.length - 1;
    if (nextIndex === null) return;
    event.preventDefault();
    const target = TABS[nextIndex];
    selectTab(target.id);
    tabRefs.current[target.id]?.focus();
  }

  const activeMatches = buckets[activeTab] || [];
  const totalCount = buckets.live.length + buckets.upcoming.length + buckets.results.length;
  const updatedLabel = formatIstClock(feed?.updatedAt);
  const cacheMinutes = feed?.cacheMinutes || 40;
  const errorMessage = fetchError || feed?.error || "";

  return (
    <section
      id="world-cricket"
      aria-labelledby="world-cricket-heading"
      className="min-w-0 scroll-mt-20"
    >
      <div className="flex flex-wrap items-end justify-between gap-3 border-b border-[var(--border)] pb-3">
        <div className="min-w-0">
          <p className="inline-flex items-center gap-1.5 text-[11px] font-semibold uppercase tracking-widest text-[var(--primary-text)]">
            <Globe2 className="h-3.5 w-3.5" aria-hidden="true" />
            World Cricket
          </p>
          <h2 id="world-cricket-heading" className="mt-1 text-xl font-bold tracking-tight text-[var(--text)]">
            Real Matches
          </h2>
          <p className="mt-0.5 text-xs text-[var(--muted)]">
            Source: CricketData.org · cached every {cacheMinutes} min
            {updatedLabel ? ` · updated ${updatedLabel}` : ""}
          </p>
        </div>

        <button
          type="button"
          onClick={onRetry}
          disabled={loading}
          className="inline-flex shrink-0 items-center gap-1.5 rounded-xl border border-[var(--border)] bg-[var(--surface)] px-3 py-2 text-xs font-medium text-[var(--text)] transition hover:border-[var(--primary-border)] hover:bg-[var(--surface-elevated)] disabled:opacity-60"
        >
          <RefreshCw className={`h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`} aria-hidden="true" />
          Refresh
        </button>
      </div>

      {/* Accessible tablist */}
      <div
        role="tablist"
        aria-label="Real match categories"
        className="mt-4 grid grid-cols-3 gap-1.5 rounded-xl border border-[var(--border)] bg-[var(--surface-sunken)] p-1"
      >
        {TABS.map((tab, idx) => {
          const isSelected = activeTab === tab.id;
          const count = buckets[tab.id].length;
          return (
            <button
              key={tab.id}
              ref={(el) => {
                tabRefs.current[tab.id] = el;
              }}
              id={`tab-${tab.id}`}
              type="button"
              role="tab"
              aria-selected={isSelected}
              aria-controls={`panel-${tab.id}`}
              tabIndex={isSelected ? 0 : -1}
              onClick={() => selectTab(tab.id)}
              onKeyDown={(e) => handleTabKeyDown(e, idx)}
              className={`flex min-w-0 items-center justify-center gap-1.5 rounded-lg px-2 py-2 text-xs font-semibold transition sm:text-sm ${
                isSelected
                  ? "bg-[var(--primary)] text-[var(--on-primary)]"
                  : "text-[var(--muted)] hover:bg-[var(--surface)] hover:text-[var(--text)]"
              }`}
            >
              <span className="truncate">{tab.label}</span>
              <span
                className={`rounded-full px-1.5 py-0.5 font-mono text-[10px] tabular-nums ${
                  isSelected
                    ? "bg-[var(--on-primary)]/20 text-[var(--on-primary)]"
                    : "bg-[var(--surface)] text-[var(--muted)]"
                }`}
              >
                {count}
              </span>
            </button>
          );
        })}
      </div>

      {/* Stale cache banner when showing previously cached matches after a refresh error */}
      {feed?.stale && errorMessage && totalCount > 0 && (
        <div
          role="status"
          className="mt-3 flex items-start gap-2 rounded-xl border border-[var(--amber-border)] bg-[var(--amber-soft)] px-3.5 py-2.5 text-xs text-[var(--amber-text)]"
        >
          <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
          <span>{errorMessage}</span>
        </div>
      )}

      {/* Tabpanel */}
      <div
        id={`panel-${activeTab}`}
        role="tabpanel"
        aria-labelledby={`tab-${activeTab}`}
        tabIndex={0}
        className="mt-4 rounded-2xl focus-visible:outline focus-visible:outline-2 focus-visible:outline-[var(--primary)]"
      >
        {loading && !feed ? (
          <div className="space-y-3" aria-label="Loading real matches">
            {[1, 2, 3].map((n) => (
              <div
                key={n}
                className="h-36 animate-pulse rounded-2xl border border-[var(--border)] bg-[var(--surface)]"
              />
            ))}
          </div>
        ) : feed?.configured === false ? (
          <div className="rounded-2xl border border-[var(--border)] bg-[var(--surface)] px-5 py-8 text-center">
            <Globe2 className="mx-auto h-7 w-7 text-[var(--muted)]" aria-hidden="true" />
            <p className="mt-2.5 text-sm font-semibold text-[var(--text)]">Real match feed not configured</p>
            <p className="mx-auto mt-1 max-w-md text-xs leading-relaxed text-[var(--muted)]">
              Add a CricketData.org key in{" "}
              <code className="rounded bg-[var(--surface-sunken)] px-1.5 py-0.5 text-[11px] font-medium text-[var(--primary-text)]">
                CRICKET_API_KEY
              </code>{" "}
              on the server to display Live, Upcoming, and Result fixtures. The simulated match above runs independently.
            </p>
          </div>
        ) : errorMessage && totalCount === 0 ? (
          <div
            role="alert"
            className="rounded-2xl border border-[var(--live-border)] bg-[var(--live-soft)] p-5 text-sm text-[var(--live-text)]"
          >
            <div className="flex items-start gap-2.5">
              <AlertTriangle className="mt-0.5 h-5 w-5 shrink-0" aria-hidden="true" />
              <div className="min-w-0">
                <p className="font-semibold">Unable to load real matches</p>
                <p className="mt-1 text-xs opacity-90">{errorMessage}</p>
                <p className="mt-1 text-xs opacity-80">
                  The simulated demo match above is unaffected and remains live.
                </p>
                <button
                  type="button"
                  onClick={onRetry}
                  className="mt-3 rounded-lg border border-[var(--live-border)] bg-[var(--surface)] px-3 py-1.5 text-xs font-semibold text-[var(--live-text)] transition hover:opacity-90"
                >
                  Try again
                </button>
              </div>
            </div>
          </div>
        ) : activeMatches.length === 0 ? (
          <div className="rounded-2xl border border-[var(--border)] bg-[var(--surface)] px-5 py-8 text-center">
            {activeTab === "upcoming" ? (
              <CalendarClock className="mx-auto h-7 w-7 text-[var(--muted)]" aria-hidden="true" />
            ) : activeTab === "results" ? (
              <Trophy className="mx-auto h-7 w-7 text-[var(--muted)]" aria-hidden="true" />
            ) : (
              <Globe2 className="mx-auto h-7 w-7 text-[var(--muted)]" aria-hidden="true" />
            )}
            <p className="mt-2.5 text-sm font-semibold text-[var(--text)]">No {activeTab} matches</p>
            <p className="mx-auto mt-1 max-w-md text-xs text-[var(--muted)]">{EMPTY_COPY[activeTab]}</p>
          </div>
        ) : (
          <ul className="space-y-3">
            {activeMatches.map((match) => {
              const teams = extractTeams(match);
              const state = match.state || (match.live ? "LIVE" : activeTab.toUpperCase());
              const stateStyles =
                state === "LIVE"
                  ? "border-[var(--live-border)] bg-[var(--live-soft)] text-[var(--live-text)]"
                  : state === "RESULT"
                    ? "border-[var(--success-border)] bg-[var(--success-soft)] text-[var(--success-text)]"
                    : "border-[var(--primary-border)] bg-[var(--primary-soft)] text-[var(--primary-text)]";
              const istTime = formatIstTime(match.startTimeUtc, match.startTimeIst);
              const scores = Array.isArray(match.scores) ? match.scores : [];

              return (
                <li
                  key={match.id || match.name}
                  className="rounded-2xl border border-[var(--border)] bg-[var(--surface)] p-4 transition hover:border-[var(--border-strong)]"
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex flex-wrap items-center gap-1.5">
                      <span
                        className={`inline-flex items-center gap-1.5 rounded-full border px-2 py-0.5 text-[10px] font-bold uppercase tracking-wider ${stateStyles}`}
                      >
                        {state === "LIVE" && (
                          <span className="kb-live-dot h-1.5 w-1.5 rounded-full bg-[var(--live)]" aria-hidden="true" />
                        )}
                        {state}
                      </span>
                      {match.matchType && (
                        <span className="rounded-full border border-[var(--border)] bg-[var(--surface-sunken)] px-2 py-0.5 text-[10px] font-semibold uppercase tracking-wide text-[var(--muted)]">
                          {match.matchType}
                        </span>
                      )}
                    </div>

                    <span className="inline-flex items-center gap-1 text-[11px] text-[var(--muted)]">
                      <Clock className="h-3 w-3 shrink-0" aria-hidden="true" />
                      <span>{istTime}</span>
                    </span>
                  </div>

                  <h3 className="mt-2.5 text-sm font-bold text-[var(--text)] sm:text-[15px]">
                    {match.name || teams.join(" vs ") || "Cricket Match"}
                  </h3>

                  {/* Teams */}
                  {teams.length > 0 && (
                    <div className="mt-3 grid gap-2 sm:grid-cols-2">
                      {teams.map((team, i) => (
                        <div
                          key={`${team}-${i}`}
                          className="flex min-w-0 items-center gap-2.5 rounded-xl border border-[var(--border)] bg-[var(--surface-sunken)] px-3 py-2"
                        >
                          <span
                            aria-hidden="true"
                            className="flex h-7 w-7 shrink-0 items-center justify-center rounded-lg bg-[var(--primary-soft)] font-mono text-[10px] font-bold text-[var(--primary-text)] ring-1 ring-[var(--primary-border)]"
                          >
                            {teamMonogram(team)}
                          </span>
                          <span className="truncate text-xs font-semibold text-[var(--text)] sm:text-[13px]">
                            {team}
                          </span>
                        </div>
                      ))}
                    </div>
                  )}

                  {/* Innings scores */}
                  {scores.length > 0 && (
                    <div className="mt-2.5 space-y-1.5 rounded-xl border border-[var(--border)] bg-[var(--surface-sunken)] px-3 py-2.5">
                      {scores.map((score, i) => (
                        <div
                          key={`${score.inning}-${i}`}
                          className="flex items-center justify-between gap-3 text-xs"
                        >
                          <span className="truncate text-[var(--muted)]">{score.inning || `Innings ${i + 1}`}</span>
                          <span className="shrink-0 font-mono font-bold tabular-nums text-[var(--text)]">
                            {score.runs}/{score.wickets}{" "}
                            <span className="font-normal text-[var(--muted)]">({score.overs} ov)</span>
                          </span>
                        </div>
                      ))}
                    </div>
                  )}

                  {/* Status + Venue */}
                  <div className="mt-3 space-y-1.5">
                    {match.status && (
                      <p className="text-xs font-semibold text-[var(--primary-text)]">{match.status}</p>
                    )}
                    <p className="flex items-start gap-1.5 text-xs text-[var(--muted)]">
                      <MapPin className="mt-0.5 h-3.5 w-3.5 shrink-0 text-[var(--muted)]" aria-hidden="true" />
                      <span className="min-w-0 break-words">{match.venue || "Venue TBA"}</span>
                    </p>
                  </div>
                </li>
              );
            })}
          </ul>
        )}
      </div>
    </section>
  );
}
