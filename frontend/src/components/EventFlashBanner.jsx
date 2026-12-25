"use client";

import { AlertTriangle, Flame, Sparkles } from "lucide-react";

/**
 * High-contrast, always-visible flash banner for FOUR, SIX, and WICKET events.
 * Uses CSS slide-in (no opacity:0 blur delay) so text is visible immediately on every browser,
 * including when prefers-reduced-motion is enabled.
 *
 * @param {{event: {seq: number, label: "FOUR"|"SIX"|"WICKET"}|null}} props
 */
export default function EventFlashBanner({ event }) {
  if (!event) return null;

  const meta = {
    FOUR: {
      box: "border-sky-400/50 bg-sky-500/20 text-sky-100",
      icon: Sparkles,
      text: "FOUR! Boundary hit"
    },
    SIX: {
      box: "border-violet-400/50 bg-violet-500/20 text-violet-100",
      icon: Flame,
      text: "SIX! Maximum"
    },
    WICKET: {
      box: "border-rose-400/55 bg-rose-500/20 text-rose-100",
      icon: AlertTriangle,
      text: "WICKET! Out"
    }
  }[event.label];

  if (!meta) return null;
  const Icon = meta.icon;

  return (
    <div
      key={`${event.seq}-${event.label}`}
      role="status"
      aria-live="assertive"
      className={`kb-feed-enter flex items-center justify-center gap-2 rounded-xl border px-3 py-2 text-center text-sm font-extrabold uppercase tracking-wide ${meta.box}`}
    >
      <Icon className="h-4 w-4 shrink-0" aria-hidden="true" />
      <span>{meta.text}</span>
    </div>
  );
}
