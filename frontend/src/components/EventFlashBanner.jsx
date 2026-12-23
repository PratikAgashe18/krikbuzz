"use client";

import BlurText from "@/components/BlurText";

/**
 * Short non-blocking React Bits BlurText highlight for FOUR, SIX, and WICKET events.
 * Uses pure text nodes and honors prefers-reduced-motion.
 * @param {{event: {seq: number, label: "FOUR"|"SIX"|"WICKET"}|null}} props
 */
export default function EventFlashBanner({ event }) {
  if (!event) return null;

  const styles = {
    FOUR: "border-sky-400/40 bg-sky-500/15 text-sky-200",
    SIX: "border-violet-400/40 bg-violet-500/15 text-violet-200",
    WICKET: "border-rose-400/45 bg-rose-500/18 text-rose-200"
  };

  const labels = {
    FOUR: "FOUR! Boundary hit",
    SIX: "SIX! Maximum",
    WICKET: "WICKET! Out"
  };

  return (
    <div
      key={`${event.seq}-${event.label}`}
      className={`flex items-center justify-center rounded-xl border px-3 py-1.5 text-center ${styles[event.label]}`}
      aria-live="assertive"
    >
      <BlurText
        text={labels[event.label]}
        delay={40}
        stepDuration={0.18}
        blur={6}
        distance={16}
        trigger="load"
        animateBy="words"
        className="justify-center text-sm font-extrabold tracking-wide uppercase"
      />
    </div>
  );
}
