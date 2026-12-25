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
        <FileText className="h-4 w-4 text-[var(--amber-text)]" aria-hidden="true" />
        <h2 className="text-sm font-bold text-[var(--text)]">Innings Summary</h2>
      </div>
      <div className="mt-3 space-y-3">
        {summaries.map((s) => (
          <div
            key={`${s.runId}-${s.innings}`}
            className="rounded-xl border border-[var(--border)] bg-[var(--surface-sunken)] p-3"
          >
            <div className="flex flex-wrap items-center justify-between gap-2">
              <span className="text-xs font-semibold text-[var(--text)]">
                Innings {s.innings} ·{" "}
                <span className="font-mono text-[var(--primary-text)]">
                  {s.runs}/{s.wickets}
                </span>{" "}
                <span className="text-[var(--muted)]">({s.overs} ov)</span>
              </span>
              <span className="rounded-full border border-[var(--border)] bg-[var(--surface)] px-2 py-0.5 text-[10px] font-medium text-[var(--muted)]">
                {s.source === "LLM" ? "AI worded" : "Stats summary"}
              </span>
            </div>
            <ul className="mt-2 space-y-1.5 text-xs text-[var(--text)]">
              {(s.highlights || []).map((line, idx) => (
                <li key={idx} className="flex gap-2">
                  <span className="font-mono font-semibold text-[var(--primary-text)]">{idx + 1}.</span>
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
