"use client";

import { Clock, RefreshCw } from "lucide-react";
import TeamBadge from "@/components/TeamBadge";

/**
 * Formats an extras breakdown concisely strictly from stored ball counts.
 * @param {{total:number,wides:number,noBalls:number,byes:number,legByes:number}} extras
 * @returns {string}
 */
function formatExtrasDetail(extras) {
  if (!extras) return "w 0, nb 0, b 0, lb 0";
  return `w ${extras.wides ?? 0}, nb ${extras.noBalls ?? 0}, b ${extras.byes ?? 0}, lb ${extras.legByes ?? 0}`;
}

/**
 * Renders one innings card (batting, extras, total, yet to bat, bowling with maidens, fall of wickets).
 * Never invents dismissal details beyond what is stored on each ball.
 *
 * @param {{
 *   data: import("@/lib/types").FullInningsDto,
 *   oversLimit: number,
 *   target: number|null,
 *   isLiveInnings: boolean
 * }} props
 */
function InningsSection({ data, oversLimit, target, isLiveInnings }) {
  const headingId = `innings-${data.innings}-heading`;

  if (!data.started) {
    return (
      <section
        aria-labelledby={headingId}
        className="rounded-2xl border border-[var(--border)] bg-[var(--surface)] p-4 sm:p-5"
      >
        <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[var(--border)] pb-3">
          <div className="flex min-w-0 items-center gap-2.5">
            <TeamBadge name={data.battingTeam} size="sm" />
            <div className="min-w-0">
              <p className="text-[11px] font-semibold uppercase tracking-widest text-[var(--muted)]">
                Innings {data.innings}
              </p>
              <h2 id={headingId} className="truncate text-base font-bold text-[var(--text)] sm:text-lg">
                {data.battingTeam}
                <span className="ml-1.5 text-xs font-normal text-[var(--muted)]">
                  vs {data.bowlingTeam}
                </span>
              </h2>
            </div>
          </div>
          <span className="rounded-full border border-[var(--border)] bg-[var(--surface-sunken)] px-2.5 py-0.5 text-[10px] font-semibold uppercase tracking-wide text-[var(--muted)]">
            Not started
          </span>
        </div>

        <div className="mt-4 flex flex-col items-center justify-center rounded-xl border border-dashed border-[var(--border-strong)] bg-[var(--surface-sunken)] px-4 py-8 text-center">
          <Clock className="h-6 w-6 text-[var(--muted)]" aria-hidden="true" />
          <p className="mt-2 text-sm font-semibold text-[var(--text)]">
            Innings {data.innings} has not started yet
          </p>
          <p className="mt-1 max-w-sm text-xs text-[var(--muted)]">
            {data.innings === 2 && target != null
              ? `${data.battingTeam} will chase a target of ${target} runs in ${oversLimit} overs.`
              : `Target and innings ${data.innings} stats will appear live once the first ball is bowled.`}
          </p>
        </div>
      </section>
    );
  }

  return (
    <section
      aria-labelledby={headingId}
      className="min-w-0 rounded-2xl border border-[var(--border)] bg-[var(--surface)] p-3.5 sm:p-5"
    >
      {/* Innings header */}
      <div className="flex flex-wrap items-end justify-between gap-2 border-b border-[var(--border)] pb-3">
        <div className="flex min-w-0 items-center gap-3">
          <TeamBadge name={data.battingTeam} size="sm" />
          <div className="min-w-0">
            <div className="flex items-center gap-2">
              <p className="text-[11px] font-semibold uppercase tracking-widest text-[var(--primary-text)]">
                Innings {data.innings}
              </p>
              {isLiveInnings && (
                <span className="inline-flex items-center gap-1 rounded-full border border-[var(--live-border)] bg-[var(--live-soft)] px-2 py-0.5 text-[10px] font-semibold uppercase text-[var(--live-text)]">
                  <span className="kb-live-dot h-1.5 w-1.5 rounded-full bg-[var(--live)]" aria-hidden="true" />
                  Batting
                </span>
              )}
            </div>
            <h2 id={headingId} className="mt-0.5 truncate text-base font-bold text-[var(--text)] sm:text-lg">
              {data.battingTeam}
            </h2>
            <p className="text-[11px] text-[var(--muted)]">vs {data.bowlingTeam}</p>
          </div>
        </div>

        <div className="text-right font-mono tabular-nums">
          <p className="text-xl font-extrabold text-[var(--text)] sm:text-2xl">
            {data.runs}
            <span className="text-[var(--primary-text)]">/{data.wickets}</span>
          </p>
          <p className="text-[11px] text-[var(--muted)]">
            {data.overs}/{oversLimit} ov · RR {Number(data.runRate || 0).toFixed(2)}
          </p>
        </div>
      </div>

      {/* Batting table */}
      <div className="mt-4">
        <h3 className="mb-2 text-[11px] font-semibold uppercase tracking-wider text-[var(--muted)]">
          Batting
        </h3>
        <div className="kb-scroll overflow-x-auto rounded-xl border border-[var(--border)] bg-[var(--surface-sunken)]">
          <table className="w-full table-auto text-left text-xs">
            <thead className="border-b border-[var(--border)] text-[10px] uppercase tracking-wider text-[var(--muted)]">
              <tr>
                <th className="py-2 pl-2.5 pr-1 font-medium sm:pl-3">Batter</th>
                <th className="px-1.5 py-2 text-right font-medium sm:px-2">R</th>
                <th className="px-1.5 py-2 text-right font-medium sm:px-2">B</th>
                <th className="px-1.5 py-2 text-right font-medium sm:px-2">4s</th>
                <th className="px-1.5 py-2 text-right font-medium sm:px-2">6s</th>
                <th className="py-2 pl-1.5 pr-2.5 text-right font-medium sm:pr-3">SR</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[var(--border)]">
              {data.batters.map((batter) => (
                <tr key={batter.name} className="align-top text-[var(--text)]">
                  <td className="min-w-[112px] py-2 pl-2.5 pr-1 sm:pl-3">
                    <p className="truncate font-semibold leading-tight">
                      {batter.name}
                      {batter.onStrike && (
                        <span className="ml-1 font-bold text-[var(--primary-text)]" aria-label="On strike">
                          *
                        </span>
                      )}
                    </p>
                    <p
                      className={`mt-0.5 text-[10px] leading-tight ${
                        batter.out ? "text-[var(--muted)]" : "font-medium text-[var(--primary-text)]"
                      }`}
                    >
                      {batter.dismissal || (batter.out ? "out" : "not out")}
                    </p>
                  </td>
                  <td className="px-1.5 py-2 text-right font-mono font-bold tabular-nums sm:px-2">
                    {batter.runs}
                  </td>
                  <td className="px-1.5 py-2 text-right font-mono tabular-nums text-[var(--muted)] sm:px-2">
                    {batter.ballsFaced}
                  </td>
                  <td className="px-1.5 py-2 text-right font-mono tabular-nums text-[var(--four-text)] sm:px-2">
                    {batter.fours}
                  </td>
                  <td className="px-1.5 py-2 text-right font-mono tabular-nums text-[var(--six-text)] sm:px-2">
                    {batter.sixes}
                  </td>
                  <td className="py-2 pl-1.5 pr-2.5 text-right font-mono tabular-nums text-[var(--muted)] sm:pr-3">
                    {Number(batter.strikeRate || 0).toFixed(1)}
                  </td>
                </tr>
              ))}
            </tbody>
            <tfoot className="divide-y divide-[var(--border)] border-t border-[var(--border-strong)] bg-[var(--surface-elevated)]">
              <tr>
                <td colSpan={4} className="py-2 pl-2.5 pr-1 text-[11px] text-[var(--muted)] sm:pl-3">
                  <span className="font-semibold text-[var(--text)]">Extras</span>{" "}
                  <span>({formatExtrasDetail(data.extras)})</span>
                </td>
                <td
                  colSpan={2}
                  className="py-2 pl-1 pr-2.5 text-right font-mono text-xs font-bold tabular-nums text-[var(--text)] sm:pr-3"
                >
                  {data.extras?.total ?? 0}
                </td>
              </tr>
              <tr>
                <td colSpan={3} className="py-2.5 pl-2.5 pr-1 text-xs font-bold text-[var(--text)] sm:pl-3">
                  Total
                  <span className="ml-1.5 font-mono text-[11px] font-normal text-[var(--muted)]">
                    ({data.overs} ov, RR {Number(data.runRate || 0).toFixed(2)})
                  </span>
                </td>
                <td
                  colSpan={3}
                  className="py-2.5 pl-1 pr-2.5 text-right font-mono text-sm font-extrabold tabular-nums text-[var(--primary-text)] sm:pr-3"
                >
                  {data.runs}/{data.wickets}
                </td>
              </tr>
            </tfoot>
          </table>
        </div>

        {/* Yet to bat (only shown when roster is known) */}
        {Array.isArray(data.yetToBat) && data.yetToBat.length > 0 && (
          <div className="mt-2.5 rounded-xl border border-[var(--border)] bg-[var(--surface-sunken)] px-3 py-2.5 text-xs">
            <span className="font-semibold text-[var(--muted)]">Yet to bat: </span>
            <span className="text-[var(--text)]">{data.yetToBat.join(", ")}</span>
          </div>
        )}
      </div>

      {/* Bowling table */}
      <div className="mt-5">
        <h3 className="mb-2 text-[11px] font-semibold uppercase tracking-wider text-[var(--muted)]">
          Bowling
        </h3>
        <div className="kb-scroll overflow-x-auto rounded-xl border border-[var(--border)] bg-[var(--surface-sunken)]">
          <table className="w-full table-auto text-left text-xs">
            <thead className="border-b border-[var(--border)] text-[10px] uppercase tracking-wider text-[var(--muted)]">
              <tr>
                <th className="py-2 pl-2.5 pr-1 font-medium sm:pl-3">Bowler</th>
                <th className="px-1.5 py-2 text-right font-medium sm:px-2">O</th>
                <th className="px-1.5 py-2 text-right font-medium sm:px-2">M</th>
                <th className="px-1.5 py-2 text-right font-medium sm:px-2">R</th>
                <th className="px-1.5 py-2 text-right font-medium sm:px-2">W</th>
                <th className="py-2 pl-1.5 pr-2.5 text-right font-medium sm:pr-3">Econ</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[var(--border)]">
              {data.bowlers.map((bowler) => (
                <tr key={bowler.name} className="text-[var(--text)]">
                  <td className="min-w-[112px] truncate py-2 pl-2.5 pr-1 font-semibold sm:pl-3">
                    {bowler.name}
                  </td>
                  <td className="px-1.5 py-2 text-right font-mono tabular-nums text-[var(--muted)] sm:px-2">
                    {bowler.overs}
                  </td>
                  <td className="px-1.5 py-2 text-right font-mono tabular-nums text-[var(--muted)] sm:px-2">
                    {bowler.maidens}
                  </td>
                  <td className="px-1.5 py-2 text-right font-mono tabular-nums text-[var(--muted)] sm:px-2">
                    {bowler.runsConceded}
                  </td>
                  <td className="px-1.5 py-2 text-right font-mono font-bold tabular-nums text-[var(--live-text)] sm:px-2">
                    {bowler.wickets}
                  </td>
                  <td className="py-2 pl-1.5 pr-2.5 text-right font-mono tabular-nums text-[var(--muted)] sm:pr-3">
                    {Number(bowler.economy || 0).toFixed(2)}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      {/* Fall of wickets */}
      <div className="mt-5">
        <h3 className="mb-2 text-[11px] font-semibold uppercase tracking-wider text-[var(--muted)]">
          Fall of wickets
        </h3>
        {Array.isArray(data.fallOfWickets) && data.fallOfWickets.length > 0 ? (
          <ol className="flex flex-wrap gap-2">
            {data.fallOfWickets.map((fow) => (
              <li
                key={`${fow.wicketNumber}-${fow.over}-${fow.batter}`}
                className="inline-flex max-w-full flex-wrap items-baseline gap-x-1.5 rounded-xl border border-[var(--border)] bg-[var(--surface-sunken)] px-2.5 py-1.5 text-xs"
              >
                <span className="font-mono font-bold tabular-nums text-[var(--live-text)]">
                  {fow.wicketNumber}-{fow.score}
                </span>
                <span className="font-mono text-[11px] tabular-nums text-[var(--muted)]">
                  ({fow.over})
                </span>
                <span className="truncate font-medium text-[var(--text)]">{fow.batter}</span>
                {fow.wicketType && (
                  <span className="text-[10px] lowercase text-[var(--muted)]">
                    · {fow.wicketType}
                  </span>
                )}
              </li>
            ))}
          </ol>
        ) : (
          <p className="rounded-xl border border-[var(--border)] bg-[var(--surface-sunken)] px-3 py-2.5 text-xs text-[var(--muted)]">
            No wickets fallen yet.
          </p>
        )}
      </div>
    </section>
  );
}

/**
 * Full match scorecard panel displaying both innings using stored balls from
 * GET /api/matches/{id}/full-scorecard. Updates live as new balls arrive.
 *
 * @param {{
 *   fullScorecard: import("@/lib/types").FullScorecardDto|null,
 *   loading: boolean,
 *   error: string,
 *   onRetry: () => void
 * }} props
 */
export default function FullScorecardPanel({ fullScorecard, loading, error, onRetry }) {
  if (loading && !fullScorecard) {
    return (
      <div className="space-y-4" aria-label="Loading full scorecard">
        <div className="h-72 animate-pulse rounded-2xl border border-[var(--border)] bg-[var(--surface)]" />
        <div className="h-44 animate-pulse rounded-2xl border border-[var(--border)] bg-[var(--surface)]" />
      </div>
    );
  }

  if (error && !fullScorecard) {
    return (
      <div
        role="alert"
        className="rounded-2xl border border-[var(--live-border)] bg-[var(--live-soft)] p-5 text-center text-sm text-[var(--live-text)]"
      >
        <p className="font-semibold">Unable to load full scorecard</p>
        <p className="mt-1 text-xs opacity-90">{error}</p>
        <button
          type="button"
          onClick={onRetry}
          className="mt-3 rounded-lg border border-[var(--live-border)] bg-[var(--surface)] px-3 py-1.5 text-xs font-semibold text-[var(--live-text)] hover:opacity-90"
        >
          Retry
        </button>
      </div>
    );
  }

  if (!fullScorecard) {
    return null;
  }

  const isLive = fullScorecard.status === "LIVE";

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="text-xs text-[var(--muted)]">
          Calculated directly from stored balls · updates live (ball #{fullScorecard.lastSeq})
        </p>
        <button
          type="button"
          onClick={onRetry}
          className="inline-flex items-center gap-1 rounded-lg border border-[var(--border)] bg-[var(--surface)] px-2.5 py-1 text-[11px] font-medium text-[var(--muted)] transition hover:border-[var(--primary-border)] hover:text-[var(--text)]"
        >
          <RefreshCw className={`h-3 w-3 ${loading ? "animate-spin" : ""}`} aria-hidden="true" />
          Refresh scorecard
        </button>
      </div>

      <InningsSection
        data={fullScorecard.innings1}
        oversLimit={fullScorecard.oversLimit}
        target={null}
        isLiveInnings={isLive && fullScorecard.activeInnings === 1}
      />

      <InningsSection
        data={fullScorecard.innings2}
        oversLimit={fullScorecard.oversLimit}
        target={fullScorecard.target}
        isLiveInnings={isLive && fullScorecard.activeInnings === 2}
      />
    </div>
  );
}
