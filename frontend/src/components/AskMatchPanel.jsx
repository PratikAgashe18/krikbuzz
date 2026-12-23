"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { Loader2, Mic, Sparkles } from "lucide-react";
import { api } from "@/lib/api";

const MAX_Q_LEN = 300;
const SUGGESTIONS = ["Who is the top scorer?", "What is the score?", "Last over?", "Extras?"];

/**
 * Ask the Match panel backed by verified server-side cricket stat queries.
 * Renders all answers strictly as plain text nodes (never HTML).
 * @param {{matchId: string, user: import("@/lib/types").UserDto|null}} props
 */
export default function AskMatchPanel({ matchId, user }) {
  const [question, setQuestion] = useState("");
  const [answer, setAnswer] = useState("");
  const [lastAsked, setLastAsked] = useState("");
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");

  const [canListen, setCanListen] = useState(false);
  const [listening, setListening] = useState(false);

  useEffect(() => {
    setCanListen(Boolean(window.SpeechRecognition || window.webkitSpeechRecognition));
  }, []);

  function askByVoice() {
    const Recognition = window.SpeechRecognition || window.webkitSpeechRecognition;
    const recognition = new Recognition();
    recognition.lang = "en-IN";
    recognition.onresult = (event) => {
      const heard = event.results[0][0].transcript.slice(0, MAX_Q_LEN);
      setQuestion(heard);
      submitQuestion(heard, true);
    };
    recognition.onerror = () => setError("Could not hear you. Check microphone access or type instead.");
    recognition.onend = () => setListening(false);
    setError("");
    setListening(true);
    recognition.start();
  }

  async function submitQuestion(qText, speakAnswer = false) {
    const trimmed = qText.trim();
    if (!trimmed) return;
    setError("");
    setLoading(true);
    try {
      const res = await api.askMatch(matchId, trimmed);
      setLastAsked(trimmed);
      setAnswer(res?.answer || "No answer returned.");
      setQuestion("");
      if (speakAnswer && res?.answer && window.speechSynthesis) {
        window.speechSynthesis.speak(new SpeechSynthesisUtterance(res.answer));
      }
    } catch (err) {
      if (err?.status === 429) {
        setError("Rate limit reached — please wait a moment before asking again.");
      } else {
        setError(err?.message || "Could not answer right now.");
      }
    } finally {
      setLoading(false);
    }
  }

  function handleSubmit(e) {
    e.preventDefault();
    submitQuestion(question);
  }

  return (
    <section
      aria-label="Ask the Match AI"
      className="rounded-2xl border border-[var(--border)] bg-[var(--surface)] p-4"
    >
      <div className="flex items-center gap-2">
        <Sparkles className="h-4 w-4 text-violet-400" aria-hidden="true" />
        <h2 className="text-sm font-bold text-white">Ask the Match</h2>
      </div>
      <p className="mt-1 text-xs text-[var(--muted)]">
        Every stat is computed from stored balls and verified before replying.
      </p>

      {!user ? (
        <div className="mt-3 flex items-center justify-between gap-2 rounded-xl border border-[var(--border)] bg-[#0b120f] px-3 py-2.5 text-xs text-[var(--muted)]">
          <span>Sign in to ask questions about this match.</span>
          <Link
            href="/login"
            className="shrink-0 rounded-lg bg-emerald-500 px-2.5 py-1 text-[11px] font-semibold text-[#04120c] hover:bg-emerald-400"
          >
            Sign in
          </Link>
        </div>
      ) : (
        <div className="mt-3 space-y-2.5">
          <div className="flex flex-wrap gap-1.5">
            {SUGGESTIONS.map((s) => (
              <button
                key={s}
                type="button"
                disabled={loading}
                onClick={() => submitQuestion(s)}
                className="rounded-full border border-[var(--border)] bg-[#0b120f] px-2.5 py-1 text-[11px] text-emerald-200 transition hover:border-violet-400/50 hover:text-white disabled:opacity-50"
              >
                {s}
              </button>
            ))}
          </div>

          <form onSubmit={handleSubmit} className="flex gap-2">
            <label htmlFor="ask-input" className="sr-only">
              Ask a question about the match
            </label>
            <input
              id="ask-input"
              type="text"
              maxLength={MAX_Q_LEN}
              value={question}
              onChange={(e) => setQuestion(e.target.value)}
              placeholder="e.g. How many sixes so far?"
              className="min-w-0 flex-1 rounded-xl border border-[var(--border-strong)] bg-[#0b120f] px-3 py-2 text-xs text-white placeholder:text-[#5d776c] focus:border-violet-400"
            />
            {canListen && (
              <button
                type="button"
                onClick={askByVoice}
                disabled={loading || listening}
                aria-label={listening ? "Listening" : "Ask by voice"}
                className="shrink-0 rounded-xl border border-[var(--border-strong)] px-3 py-2 text-white disabled:opacity-50"
              >
                <Mic className={`h-4 w-4 ${listening ? "animate-pulse text-rose-400" : ""}`} aria-hidden="true" />
              </button>
            )}
            <button
              type="submit"
              disabled={loading || !question.trim()}
              className="inline-flex shrink-0 items-center justify-center rounded-xl bg-violet-500 px-3 py-2 text-xs font-semibold text-white transition hover:bg-violet-400 disabled:opacity-50"
            >
              {loading ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" /> : "Ask"}
            </button>
          </form>

          {error && (
            <p role="alert" className="rounded-xl border border-rose-500/35 bg-rose-500/10 px-3 py-2 text-xs text-rose-200">
              {error}
            </p>
          )}

          {answer && (
            <div className="rounded-xl border border-violet-500/30 bg-violet-500/10 p-3 text-xs">
              <p className="text-[10px] font-semibold uppercase tracking-wide text-violet-300">
                Q: {lastAsked}
              </p>
              <p className="mt-1 leading-relaxed text-white">{answer}</p>
            </div>
          )}
        </div>
      )}
    </section>
  );
}
