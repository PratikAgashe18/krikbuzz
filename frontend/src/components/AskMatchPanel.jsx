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
        <Sparkles className="h-4 w-4 text-[var(--six-text)]" aria-hidden="true" />
        <h2 className="text-sm font-bold text-[var(--text)]">Ask the Match</h2>
      </div>
      <p className="mt-1 text-xs text-[var(--muted)]">
        Every stat is computed from stored balls and verified before replying.
      </p>

      {!user ? (
        <div className="mt-3 flex items-center justify-between gap-2 rounded-xl border border-[var(--border)] bg-[var(--surface-sunken)] px-3 py-2.5 text-xs text-[var(--muted)]">
          <span>Sign in to ask questions about this match.</span>
          <Link
            href="/login"
            className="shrink-0 rounded-lg bg-[var(--primary)] px-2.5 py-1 text-[11px] font-semibold text-[var(--on-primary)] hover:bg-[var(--primary-hover)]"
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
                className="rounded-full border border-[var(--border)] bg-[var(--surface-sunken)] px-2.5 py-1 text-[11px] text-[var(--primary-text)] transition hover:border-[var(--six-border)] hover:text-[var(--text)] disabled:opacity-50"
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
              className="min-w-0 flex-1 rounded-xl border border-[var(--border-strong)] bg-[var(--surface-sunken)] px-3 py-2 text-xs text-[var(--text)] placeholder:text-[var(--placeholder)] focus:border-[var(--primary)]"
            />
            {canListen && (
              <button
                type="button"
                onClick={askByVoice}
                disabled={loading || listening}
                aria-label={listening ? "Listening" : "Ask by voice"}
                className="shrink-0 rounded-xl border border-[var(--border-strong)] bg-[var(--surface-sunken)] px-3 py-2 text-[var(--text)] disabled:opacity-50"
              >
                <Mic className={`h-4 w-4 ${listening ? "animate-pulse text-[var(--live)]" : ""}`} aria-hidden="true" />
              </button>
            )}
            <button
              type="submit"
              disabled={loading || !question.trim()}
              className="inline-flex shrink-0 items-center justify-center rounded-xl bg-[var(--primary)] px-3 py-2 text-xs font-semibold text-[var(--on-primary)] transition hover:bg-[var(--primary-hover)] disabled:opacity-50"
            >
              {loading ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" /> : "Ask"}
            </button>
          </form>

          {error && (
            <p role="alert" className="rounded-xl border border-[var(--live-border)] bg-[var(--live-soft)] px-3 py-2 text-xs text-[var(--live-text)]">
              {error}
            </p>
          )}

          {answer && (
            <div className="rounded-xl border border-[var(--six-border)] bg-[var(--six-soft)] p-3 text-xs">
              <p className="text-[10px] font-semibold uppercase tracking-wide text-[var(--six-text)]">
                Q: {lastAsked}
              </p>
              <p className="mt-1 leading-relaxed text-[var(--text)]">{answer}</p>
            </div>
          )}
        </div>
      )}
    </section>
  );
}
