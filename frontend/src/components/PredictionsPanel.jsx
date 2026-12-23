"use client";

import Link from "next/link";
import { useState } from "react";
import { CheckCircle2, Loader2, Lock, Target } from "lucide-react";
import { api } from "@/lib/api";

const BUCKETS = [
  { id: "0-5", label: "0–5 runs", hint: "Quiet over" },
  { id: "6-10", label: "6–10 runs", hint: "Par over" },
  { id: "11+", label: "11+ runs", hint: "Big over" }
];

/**
 * Computes the next open over based strictly on current scorecard snapshot and latest ball.
 * Overs are 1-indexed; before an innings starts, over 1 is open.
 * @param {import("@/lib/types").ScorecardDto|null} sc
 * @param {import("@/lib/types").BallDto|null} latestBall
 * @returns {{innings: number, over: number}|null}
 */
function computeOpenOver(sc, latestBall) {
  if (!sc) return null;
  const completedOvers = Math.floor((sc.legalBalls || 0) / 6);
  const ballsIntoCurrent = (sc.legalBalls || 0) % 6;
  let nextOver =
    ballsIntoCurrent === 0 && (sc.legalBalls || 0) === 0
      ? 1
      : completedOvers + (ballsIntoCurrent === 0 ? 1 : 2);

  // If the first delivery of an over was an illegal ball (wide/no-ball), that over has started.
  if (
    latestBall &&
    latestBall.innings === sc.innings &&
    latestBall.runId === sc.runId &&
    latestBall.over >= nextOver
  ) {
    nextOver = latestBall.over + 1;
  }

  if (nextOver <= sc.oversLimit) {
    return { innings: sc.innings, over: nextOver };
  }
  if (sc.innings === 1) {
    return { innings: 2, over: 1 };
  }
  return null;
}

/**
 * Prediction form letting signed-in fans predict runs in the next unstarted over.
 * @param {{matchId: string, scorecard: import("@/lib/types").ScorecardDto|null, latestBall?: import("@/lib/types").BallDto|null, user: import("@/lib/types").UserDto|null}} props
 */
export default function PredictionsPanel({ matchId, scorecard, latestBall = null, user }) {
  const [bucket, setBucket] = useState("6-10");
  const [submitting, setSubmitting] = useState(false);
  const [feedback, setFeedback] = useState(null);

  const openTarget = computeOpenOver(scorecard, latestBall);

  async function handleSubmit(e) {
    e.preventDefault();
    if (!openTarget) return;
    setFeedback(null);
    setSubmitting(true);
    try {
      await api.submitPrediction(matchId, {
        innings: openTarget.innings,
        over: openTarget.over,
        bucket
      });
      setFeedback({
        kind: "ok",
        text: `Prediction locked: ${bucket} runs for Innings ${openTarget.innings}, Over ${openTarget.over}.`
      });
    } catch (err) {
      setFeedback({
        kind: "err",
        text: err?.status === 409
          ? err.message || "That over is already locked or you already predicted it."
          : err?.message || "Could not submit prediction."
      });
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <section
      aria-label="Over predictions"
      className="rounded-2xl border border-[var(--border)] bg-[var(--surface)] p-4"
    >
      <div className="flex items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <Target className="h-4 w-4 text-emerald-400" aria-hidden="true" />
          <h2 className="text-sm font-bold text-white">Predict Next Over</h2>
        </div>
        {openTarget && (
          <span className="rounded-full border border-emerald-500/30 bg-emerald-500/12 px-2.5 py-0.5 font-mono text-[11px] font-semibold text-emerald-300">
            Inn {openTarget.innings} · Ov {openTarget.over}
          </span>
        )}
      </div>
      <p className="mt-1 text-xs text-[var(--muted)]">
        Exact bucket = <strong className="text-white">10 pts</strong>, adjacent ={" "}
        <strong className="text-white">3 pts</strong>. Locks on the first ball of the over.
      </p>

      {!user ? (
        <div className="mt-3 flex items-center justify-between gap-3 rounded-xl border border-[var(--border)] bg-[#0b120f] p-3">
          <div className="flex items-center gap-2 text-xs text-[var(--muted)]">
            <Lock className="h-3.5 w-3.5 shrink-0 text-amber-300" aria-hidden="true" />
            Sign in to submit predictions.
          </div>
          <Link
            href="/login"
            className="shrink-0 rounded-lg bg-emerald-500 px-3 py-1.5 text-xs font-semibold text-[#04120c] hover:bg-emerald-400"
          >
            Sign in
          </Link>
        </div>
      ) : !openTarget ? (
        <p className="mt-3 rounded-xl border border-[var(--border)] bg-[#0b120f] p-3 text-xs text-[var(--muted)]">
          No upcoming over is open right now. Next run opens soon.
        </p>
      ) : (
        <form onSubmit={handleSubmit} className="mt-3 space-y-3">
          <div role="radiogroup" aria-label="Runs bucket" className="grid grid-cols-3 gap-2">
            {BUCKETS.map((b) => {
              const selected = bucket === b.id;
              return (
                <button
                  key={b.id}
                  type="button"
                  role="radio"
                  aria-checked={selected}
                  onClick={() => setBucket(b.id)}
                  className={`rounded-xl border px-2 py-2.5 text-center transition ${
                    selected
                      ? "border-emerald-400 bg-emerald-500/18 text-white"
                      : "border-[var(--border)] bg-[#0b120f] text-[var(--muted)] hover:border-[var(--border-strong)] hover:text-white"
                  }`}
                >
                  <div className="font-mono text-xs font-bold">{b.label}</div>
                  <div className="mt-0.5 text-[10px] opacity-80">{b.hint}</div>
                </button>
              );
            })}
          </div>

          <button
            type="submit"
            disabled={submitting}
            className="flex w-full items-center justify-center gap-2 rounded-xl bg-emerald-500 px-3 py-2 text-xs font-semibold text-[#04120c] transition hover:bg-emerald-400 disabled:opacity-60"
          >
            {submitting ? (
              <>
                <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden="true" />
                Locking prediction…
              </>
            ) : (
              `Lock ${bucket} for Over ${openTarget.over}`
            )}
          </button>

          {feedback && (
            <div
              role={feedback.kind === "err" ? "alert" : "status"}
              className={`flex items-start gap-2 rounded-xl border px-3 py-2 text-xs ${
                feedback.kind === "ok"
                  ? "border-emerald-500/35 bg-emerald-500/12 text-emerald-200"
                  : "border-amber-500/40 bg-amber-500/12 text-amber-200"
              }`}
            >
              {feedback.kind === "ok" && (
                <CheckCircle2 className="mt-0.5 h-3.5 w-3.5 shrink-0 text-emerald-400" aria-hidden="true" />
              )}
              <span>{feedback.text}</span>
            </div>
          )}
        </form>
      )}
    </section>
  );
}
