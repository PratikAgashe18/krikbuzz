"use client";

import { FileText } from "lucide-react";

/**
 * Displays completed innings summaries (3 computed highlights each).
 * @param {{summaries: import("@/lib/types").InningsSummaryDto[]}} props
 */
export default function InningsSummaryPanel({ summaries }) {
  if (!summaries || summaries.length === 0) {
    return null;
  }

  return (
    <section
      aria-label="Innings summaries"
      className="rounded-2xl border border-[var(--border)] bg-[var(--surface)] p-4"
    >
      <div className="flex items-center gap-2">
        <FileText className="h-4 w-4 text-amber-400" aria-hidden="true" />
        <h2 className="text-sm font-bold text-white">Innings Summary</h2>
      </div>
      <div className="mt-3 space-y-3">
        {summaries.map((s) => (
          <div
            key={`${s.runId}-${s.innings}`}
            className="rounded-xl border border-[var(--border)] bg-[#0b120f] p-3"
          >
            <div className="flex flex-wrap items-center justify-between gap-2">
              <span className="text-xs font-semibold text-white">
                Innings {s.innings} ·{" "}
                <span className="font-mono text-emerald-300">
                  {s.runs}/{s.wickets}
                </span>{" "}
                <span className="text-[var(--muted)]">({s.overs} ov)</span>
              </span>
              <span className="rounded-full border border-[var(--border)] bg-white/5 px-2 py-0.5 text-[10px] font-medium text-[var(--muted)]">
                {s.source === "LLM" ? "AI worded" : "Stats summary"}
              </span>
            </div>
            <ul className="mt-2 space-y-1.5 text-xs text-emerald-50/90">
              {(s.highlights || []).map((line, idx) => (
                <li key={idx} className="flex gap-2">
                  <span className="font-mono text-emerald-400">{idx + 1}.</span>
                  <span>{line}</span>
                </li>
              ))}
            </ul>
          </div>
        ))}
      </div>
    </section>
  );
}
