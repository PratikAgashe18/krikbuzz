"use client";

import { useEffect, useState } from "react";
import { apiRequest } from "@/lib/api";

export default function RealMatches() {
  const [feed, setFeed] = useState(null);

  useEffect(() => {
    apiRequest("/api/external/matches").then(setFeed).catch(() => {});
  }, []);

  // Hidden when no API key is set, so the page never shows an empty box.
  if (!feed?.configured || !feed.matches?.length) return null;

  return (
    <section className="mt-10" aria-labelledby="real-matches">
      <div className="flex items-baseline justify-between gap-3 border-b border-[var(--border)] pb-2">
        <h2 id="real-matches" className="text-lg font-bold text-white">Around the grounds</h2>
        <p className="text-xs text-[var(--muted)]">
          CricketData.org · updated {new Date(feed.updatedAt).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" })}
        </p>
      </div>
      <ul className="divide-y divide-[var(--border)]">
        {feed.matches.map((match) => (
          <li key={match.id} className="py-3">
            <p className="text-sm font-semibold text-white">
              {match.live && <span className="mr-2 text-xs font-bold text-rose-400">LIVE</span>}
              {match.name}
            </p>
            {match.scores.map((score) => (
              <p key={score.inning} className="mt-1 flex justify-between gap-3 text-xs text-[var(--muted)]">
                <span className="truncate">{score.inning}</span>
                <span className="shrink-0 font-mono text-white">
                  {score.runs}/{score.wickets} ({score.overs})
                </span>
              </p>
            ))}
            <p className="mt-1 text-xs text-emerald-300">{match.status}</p>
          </li>
        ))}
      </ul>
    </section>
  );
}
