"use client";

import CountUp from "@/components/CountUp";
import EventFlashBanner from "@/components/EventFlashBanner";
import TeamBadge from "@/components/TeamBadge";

/**
 * Live scoreboard panel with instant aria-live updates and non-blocking CountUp.
 * @param {Object} props
 * @param {import("@/lib/types").ScorecardDto} props.scorecard
 * @param {"connecting"|"live"|"reconnecting"|"closed"} props.wsStatus
 * @param {{seq: number, label: "FOUR"|"SIX"|"WICKET"}|null} props.flashEvent
 */
export default function ScoreboardPanel({ scorecard, wsStatus, flashEvent }) {
  const battingTeam = scorecard.innings === 1 ? scorecard.teamA : scorecard.teamB;
  const bowlingTeam = scorecard.innings === 1 ? scorecard.teamB : scorecard.teamA;

  const statusMeta = {
    live: {
      label: "Live",
      dot: "bg-[var(--live)] kb-live-dot",
      badge: "border-[var(--live-border)] bg-[var(--live-soft)] text-[var(--live-text)]"
    },
    connecting: {
      label: "Connecting",
      dot: "bg-[var(--amber)]",
      badge: "border-[var(--amber-border)] bg-[var(--amber-soft)] text-[var(--amber-text)]"
    },
    reconnecting: {
      label: "Reconnecting…",
      dot: "bg-[var(--amber)] kb-live-dot",
      badge: "border-[var(--amber-border)] bg-[var(--amber-soft)] text-[var(--amber-text)]"
    },
    closed: {
      label: "Offline",
      dot: "bg-[var(--muted)]",
      badge: "border-[var(--border-strong)] bg-[var(--surface-sunken)] text-[var(--muted)]"
    }
  }[wsStatus] || {
    label: "Connecting",
    dot: "bg-[var(--amber)]",
    badge: "border-[var(--amber-border)] bg-[var(--amber-soft)] text-[var(--amber-text)]"
  };

  return (
    <section
      aria-label="Live scoreboard"
      className="rounded-2xl border border-[var(--border)] bg-[var(--surface)] p-4 sm:p-5"
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex min-w-0 items-center gap-3">
          <TeamBadge name={battingTeam} size="md" />
          <div className="min-w-0">
            <p className="truncate text-[11px] font-semibold uppercase tracking-wider text-[var(--muted)]">
              {scorecard.title} · Run #{scorecard.runNumber}
            </p>
            <h1 className="truncate text-lg font-bold text-[var(--text)] sm:text-xl">
              {battingTeam}{" "}
              <span className="text-sm font-normal text-[var(--muted)]">vs {bowlingTeam}</span>
            </h1>
          </div>
        </div>
        <span
          className={`inline-flex shrink-0 items-center gap-1.5 rounded-full border px-2.5 py-1 text-[11px] font-semibold ${statusMeta.badge}`}
        >
          <span className={`h-1.5 w-1.5 rounded-full ${statusMeta.dot}`} aria-hidden="true" />
          {statusMeta.label}
        </span>
      </div>

      {/* Instant screen-reader announcement never delayed by animation */}
      <div className="sr-only" aria-live="polite" aria-atomic="true">
        {`${battingTeam} ${scorecard.runs} for ${scorecard.wickets} in ${scorecard.overs} overs. Run rate ${Number(scorecard.runRate || 0).toFixed(2)}.`}
      </div>

      <div className="mt-4 flex flex-wrap items-baseline justify-between gap-4 rounded-xl border border-[var(--border)] bg-[var(--surface-sunken)] px-4 py-3.5">
        <div className="flex items-baseline gap-2.5">
          <div className="font-mono text-3xl font-extrabold tracking-tight text-[var(--text)] tabular-nums sm:text-4xl">
            <CountUp
              to={scorecard.runs}
              from={scorecard.runs}
              duration={0.35}
              trigger="load"
            />
            <span className="text-[var(--primary-text)]">/{scorecard.wickets}</span>
          </div>
          <span className="font-mono text-sm text-[var(--muted)] tabular-nums">
            ({scorecard.overs}/{scorecard.oversLimit} ov)
          </span>
        </div>

        <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-xs">
          <div>
            <span className="text-[var(--muted)]">CRR </span>
            <span className="font-mono font-semibold tabular-nums text-[var(--text)]">
              {Number(scorecard.runRate || 0).toFixed(2)}
            </span>
          </div>
          <div>
            <span className="text-[var(--muted)]">Extras </span>
            <span className="font-mono font-semibold tabular-nums text-[var(--text)]">
              {scorecard.extras?.total ?? 0}
            </span>
          </div>
          {scorecard.target != null && (
            <div>
              <span className="text-[var(--muted)]">Target </span>
              <span className="font-mono font-semibold tabular-nums text-[var(--amber-text)]">
                {scorecard.target}
              </span>
              {scorecard.requiredRuns != null && scorecard.requiredRuns > 0 && (
                <span className="ml-1.5 font-medium text-[var(--primary-text)]">
                  (need {scorecard.requiredRuns})
                </span>
              )}
            </div>
          )}
        </div>
      </div>

      {scorecard.innings1 && scorecard.innings === 2 && (
        <p className="mt-2 text-xs text-[var(--muted)]">
          1st innings ({scorecard.teamA}):{" "}
          <span className="font-mono font-semibold text-[var(--text)]">
            {scorecard.innings1.runs}/{scorecard.innings1.wickets}
          </span>{" "}
          ({scorecard.innings1.overs} ov)
        </p>
      )}

      {flashEvent && (
        <div className="mt-3">
          <EventFlashBanner event={flashEvent} />
        </div>
      )}

      <div className="mt-4 grid gap-3 lg:grid-cols-2">
        <div className="overflow-x-auto rounded-xl border border-[var(--border)] bg-[var(--surface-sunken)]">
          <table className="w-full min-w-[260px] text-left text-xs">
            <thead className="border-b border-[var(--border)] text-[10px] uppercase tracking-wider text-[var(--muted)]">
              <tr>
                <th className="px-3 py-2 font-medium">Batter</th>
                <th className="px-2 py-2 text-right font-medium">R</th>
                <th className="px-2 py-2 text-right font-medium">B</th>
                <th className="px-2 py-2 text-right font-medium">4s</th>
                <th className="px-2 py-2 text-right font-medium">6s</th>
                <th className="px-3 py-2 text-right font-medium">SR</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[var(--border)]">
              {scorecard.batters && scorecard.batters.length > 0 ? (
                scorecard.batters
                  .filter((b) => !b.out)
                  .slice(0, 2)
                  .map((b) => (
                    <tr key={b.name} className="text-[var(--text)]">
                      <td className="max-w-[140px] truncate px-3 py-2 font-medium">
                        {b.name}
                        {b.onStrike && (
                          <span className="ml-1 font-bold text-[var(--primary-text)]" aria-label="On strike">
                            *
                          </span>
                        )}
                      </td>
                      <td className="px-2 py-2 text-right font-mono font-bold tabular-nums">{b.runs}</td>
                      <td className="px-2 py-2 text-right font-mono text-[var(--muted)] tabular-nums">{b.ballsFaced}</td>
                      <td className="px-2 py-2 text-right font-mono text-[var(--muted)] tabular-nums">{b.fours}</td>
                      <td className="px-2 py-2 text-right font-mono text-[var(--muted)] tabular-nums">{b.sixes}</td>
                      <td className="px-3 py-2 text-right font-mono text-[var(--muted)] tabular-nums">
                        {Number(b.strikeRate || 0).toFixed(0)}
                      </td>
                    </tr>
                  ))
              ) : (
                <tr>
                  <td colSpan={6} className="px-3 py-3 text-center text-[var(--muted)]">
                    Waiting for first ball…
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>

        <div className="overflow-x-auto rounded-xl border border-[var(--border)] bg-[var(--surface-sunken)]">
          <table className="w-full min-w-[240px] text-left text-xs">
            <thead className="border-b border-[var(--border)] text-[10px] uppercase tracking-wider text-[var(--muted)]">
              <tr>
                <th className="px-3 py-2 font-medium">Bowler</th>
                <th className="px-2 py-2 text-right font-medium">O</th>
                <th className="px-2 py-2 text-right font-medium">R</th>
                <th className="px-2 py-2 text-right font-medium">W</th>
                <th className="px-3 py-2 text-right font-medium">Econ</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[var(--border)]">
              {scorecard.bowlers && scorecard.bowlers.length > 0 ? (
                scorecard.bowlers.slice(-2).reverse().map((bw) => (
                  <tr key={bw.name} className="text-[var(--text)]">
                    <td className="max-w-[140px] truncate px-3 py-2 font-medium">{bw.name}</td>
                    <td className="px-2 py-2 text-right font-mono text-[var(--muted)] tabular-nums">{bw.overs}</td>
                    <td className="px-2 py-2 text-right font-mono text-[var(--muted)] tabular-nums">{bw.runsConceded}</td>
                    <td className="px-2 py-2 text-right font-mono font-bold tabular-nums text-[var(--live-text)]">
                      {bw.wickets}
                    </td>
                    <td className="px-3 py-2 text-right font-mono text-[var(--muted)] tabular-nums">
                      {Number(bw.economy || 0).toFixed(2)}
                    </td>
                  </tr>
                ))
              ) : (
                <tr>
                  <td colSpan={5} className="px-3 py-3 text-center text-[var(--muted)]">
                    No overs bowled yet
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      </div>
    </section>
  );
}
