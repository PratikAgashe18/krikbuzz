"use client";

import AnimatedList from "@/components/AnimatedList";
import { useTheme } from "@/lib/theme";

/**
 * Formats a delivery badge label and color classes using CSS theme tokens.
 * Keeps red for wickets and clearly distinct colours for fours (teal) and sixes (violet).
 * @param {import("@/lib/types").BallDto} ball
 * @returns {{text: string, cls: string}}
 */
function ballBadge(ball) {
  if (ball.wicket) {
    return { text: "W", cls: "bg-[var(--live-soft)] text-[var(--live-text)] ring-1 ring-[var(--live-border)]" };
  }
  if (ball.extraType === "WIDE") {
    return { text: `${ball.extras}wd`, cls: "bg-[var(--amber-soft)] text-[var(--amber-text)] ring-1 ring-[var(--amber-border)]" };
  }
  if (ball.extraType === "NO_BALL") {
    return { text: `${ball.runsBat + ball.extras}nb`, cls: "bg-[var(--amber-soft)] text-[var(--amber-text)] ring-1 ring-[var(--amber-border)]" };
  }
  if (ball.extraType === "BYE") {
    return { text: `${ball.extras}b`, cls: "bg-[var(--neutral-soft)] text-[var(--text)] ring-1 ring-[var(--neutral-border)]" };
  }
  if (ball.extraType === "LEG_BYE") {
    return { text: `${ball.extras}lb`, cls: "bg-[var(--neutral-soft)] text-[var(--text)] ring-1 ring-[var(--neutral-border)]" };
  }
  if (ball.runsBat === 6) {
    return { text: "6", cls: "bg-[var(--six-soft)] text-[var(--six-text)] ring-1 ring-[var(--six-border)]" };
  }
  if (ball.runsBat === 4) {
    return { text: "4", cls: "bg-[var(--four-soft)] text-[var(--four-text)] ring-1 ring-[var(--four-border)]" };
  }
  if (ball.runsBat === 0) {
    return { text: "•", cls: "bg-[var(--surface)] text-[var(--muted)] ring-1 ring-[var(--border)]" };
  }
  return {
    text: String(ball.runsBat),
    cls: "bg-[var(--primary-soft)] text-[var(--primary-text)] ring-1 ring-[var(--primary-border)]"
  };
}

/**
 * Animated ball-by-ball commentary feed using React Bits AnimatedList.
 * Only mounts AnimatedList while visible so items never get stuck hidden inside inactive mobile tabs.
 * Commentary text is always rendered as plain React text nodes (never HTML).
 * @param {{balls: import("@/lib/types").BallDto[], commentaryMap: Record<number,string>, visible?: boolean}} props
 */
export default function BallFeedPanel({ balls, commentaryMap, visible = true }) {
  const theme = useTheme();
  const items = balls.slice(0, 40).map((ball) => ({
    id: ball.seq,
    ball,
    commentary: commentaryMap[ball.seq] || ""
  }));

  return (
    <section
      aria-label="Ball by ball commentary"
      className="rounded-2xl border border-[var(--border)] bg-[var(--surface)] p-4"
    >
      <div className="mb-3 flex items-center justify-between gap-2">
        <h2 className="text-sm font-bold text-[var(--text)]">Ball-by-Ball Commentary</h2>
        <span className="font-mono text-[11px] text-[var(--muted)]">
          {balls.length} {balls.length === 1 ? "ball" : "balls"}
        </span>
      </div>

      {items.length === 0 ? (
        <div className="rounded-xl border border-[var(--border)] bg-[var(--surface-sunken)] px-4 py-10 text-center text-xs text-[var(--muted)]">
          Waiting for the next delivery…
        </div>
      ) : visible ? (
        <AnimatedList
          items={items}
          width="100%"
          maxHeight={460}
          frame={false}
          gap={8}
          radius={12}
          animation="slide"
          animateOnce={true}
          stagger={0.02}
          showGradients={false}
          selectOnHover={false}
          theme={theme}
          accentColor="var(--primary)"
          itemClassName="!items-start ![background:var(--surface-sunken)] !py-2.5 !px-3 !shadow-none !border !border-[var(--border)] !text-[var(--text)]"
          renderItem={(item) => {
            const { ball, commentary } = item;
            const badge = ballBadge(ball);
            return (
              <div className="flex w-full min-w-0 items-start gap-3">
                <div className="flex w-10 shrink-0 flex-col items-center gap-1 pt-0.5">
                  <span
                    className={`flex h-7 w-7 items-center justify-center rounded-full font-mono text-[11px] font-extrabold ${badge.cls}`}
                  >
                    {badge.text}
                  </span>
                  <span className="font-mono text-[10px] text-[var(--muted)]">
                    {ball.over}.{ball.ballInOver}
                  </span>
                </div>
                <div className="min-w-0 flex-1">
                  <div className="flex flex-wrap items-baseline justify-between gap-x-2">
                    <p className="truncate text-xs font-semibold text-[var(--text)]">
                      {ball.bowler} to {ball.batter}
                    </p>
                    <span className="font-mono text-[10px] text-[var(--muted)]">
                      Inn {ball.innings}
                    </span>
                  </div>
                  <p className="mt-0.5 break-words text-xs leading-relaxed text-[var(--muted)]">
                    {commentary || `${ball.runsBat + ball.extras} ${ball.runsBat + ball.extras === 1 ? "run" : "runs"} (${ball.extraType === "NONE" ? "bat" : ball.extraType.toLowerCase().replace("_", " ")})${ball.wicket ? " — WICKET" : ""}.`}
                  </p>
                </div>
              </div>
            );
          }}
        />
      ) : null}
    </section>
  );
}
