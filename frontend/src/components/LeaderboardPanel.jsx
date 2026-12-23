"use client";

import { Trophy } from "lucide-react";
import AnimatedList from "@/components/AnimatedList";

/**
 * Live predictions leaderboard using React Bits AnimatedList. Never displays emails.
 * Only mounts AnimatedList while visible so items never get stuck hidden inside inactive mobile tabs.
 * @param {{entries: import("@/lib/types").LeaderboardEntryDto[], currentUserId?: string|null, visible?: boolean}} props
 */
export default function LeaderboardPanel({ entries, currentUserId = null, visible = true }) {
  const items = (entries || []).map((entry) => ({
    id: entry.userId,
    entry
  }));

  return (
    <section
      aria-label="Predictions leaderboard"
      className="rounded-2xl border border-[var(--border)] bg-[var(--surface)] p-4"
    >
      <div className="mb-3 flex items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <Trophy className="h-4 w-4 text-amber-400" aria-hidden="true" />
          <h2 className="text-sm font-bold text-white">Leaderboard</h2>
        </div>
        <span className="text-[11px] text-[var(--muted)]">Match totals</span>
      </div>

      {items.length === 0 ? (
        <div className="rounded-xl border border-[var(--border)] bg-[#0b120f] px-4 py-8 text-center text-xs text-[var(--muted)]">
          No scored predictions yet. Be the first to call an over!
        </div>
      ) : visible ? (
        <AnimatedList
          items={items}
          width="100%"
          maxHeight={300}
          frame={false}
          gap={6}
          radius={10}
          animation="fade"
          animateOnce={true}
          stagger={0.02}
          showGradients={false}
          selectOnHover={false}
          theme="dark"
          accentColor="#fbbf24"
          itemClassName="!bg-[#0b120f] !py-2 !px-3 !shadow-none !border !border-[var(--border)]"
          renderItem={({ entry }) => {
            const isYou = currentUserId && entry.userId === currentUserId;
            return (
              <div className="flex w-full min-w-0 items-center justify-between gap-3">
                <div className="flex min-w-0 items-center gap-2.5">
                  <span
                    className={`flex h-6 w-6 shrink-0 items-center justify-center rounded-full font-mono text-[11px] font-bold ${
                      entry.rank === 1
                        ? "bg-amber-400/20 text-amber-300 ring-1 ring-amber-400/40"
                        : "bg-white/5 text-[var(--muted)]"
                    }`}
                  >
                    {entry.rank}
                  </span>
                  <div className="min-w-0">
                    <p className="truncate text-xs font-semibold text-white">
                      {entry.name}
                      {isYou && (
                        <span className="ml-1.5 rounded bg-emerald-500/20 px-1 py-0.5 text-[9px] font-bold uppercase text-emerald-300">
                          You
                        </span>
                      )}
                    </p>
                    <p className="text-[10px] text-[var(--muted)]">
                      {entry.exactHits} exact · {entry.adjacentHits} close
                    </p>
                  </div>
                </div>
                <span className="shrink-0 font-mono text-sm font-extrabold tabular-nums text-emerald-300">
                  {entry.totalPoints}
                  <span className="ml-0.5 text-[10px] font-normal text-[var(--muted)]">pts</span>
                </span>
              </div>
            );
          }}
        />
      ) : null}
    </section>
  );
}
