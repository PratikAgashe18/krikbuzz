"use client";

import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { Loader2, MessageSquare, Send } from "lucide-react";
import { api } from "@/lib/api";

const MAX_CHAT_LEN = 300;

/**
 * Live moderated fan chat panel. Always renders messages as plain text nodes (never HTML).
 * @param {Object} props
 * @param {string} props.matchId
 * @param {import("@/lib/types").ChatMessageDto[]} props.messages
 * @param {import("@/lib/types").UserDto|null} props.user
 */
export default function ChatPanel({ matchId, messages, user }) {
  const [text, setText] = useState("");
  const [sending, setSending] = useState(false);
  const [error, setError] = useState("");
  const bottomRef = useRef(null);

  useEffect(() => {
    bottomRef.current?.scrollIntoView({ behavior: "smooth", block: "nearest" });
  }, [messages.length]);

  async function handleSend(e) {
    e.preventDefault();
    setError("");
    const trimmed = text.trim();
    if (!trimmed) return;
    if (trimmed.length > MAX_CHAT_LEN) {
      setError(`Message must be at most ${MAX_CHAT_LEN} characters.`);
      return;
    }

    setSending(true);
    try {
      await api.postChat(matchId, trimmed);
      setText("");
    } catch (err) {
      if (err?.status === 422) {
        setError(err.message || "Message blocked by moderation.");
      } else if (err?.status === 429) {
        setError("Too fast — max 5 messages per 10 seconds.");
      } else {
        setError(err?.message || "Could not send message.");
      }
    } finally {
      setSending(false);
    }
  }

  return (
    <section
      aria-label="Live fan chat"
      className="flex h-[380px] flex-col rounded-2xl border border-[var(--border)] bg-[var(--surface)] p-4"
    >
      <div className="flex items-center justify-between gap-2 pb-3">
        <div className="flex items-center gap-2">
          <MessageSquare className="h-4 w-4 text-[var(--primary-text)]" aria-hidden="true" />
          <h2 className="text-sm font-bold text-[var(--text)]">Live Chat</h2>
        </div>
        <span className="text-[11px] text-[var(--muted)]">AI moderated · plain text</span>
      </div>

      <div className="kb-scroll flex-1 space-y-2 overflow-y-auto rounded-xl border border-[var(--border)] bg-[var(--surface-sunken)] p-3">
        {messages.length === 0 ? (
          <p className="py-12 text-center text-xs text-[var(--muted)]">
            No messages yet. Say hello to fellow fans!
          </p>
        ) : (
          messages.map((m) => (
            <div key={m.id} className="kb-feed-enter rounded-lg border border-[var(--border)] bg-[var(--surface)] px-2.5 py-2 text-xs">
              <div className="flex items-baseline justify-between gap-2">
                <span className="truncate font-semibold text-[var(--primary-text)]">{m.userName}</span>
                <span className="shrink-0 text-[10px] text-[var(--muted)]">
                  {m.createdAt ? new Date(m.createdAt).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" }) : ""}
                </span>
              </div>
              <p className="mt-0.5 break-words text-[var(--text)]">{m.text}</p>
            </div>
          ))
        )}
        <div ref={bottomRef} />
      </div>

      {!user ? (
        <div className="mt-3 flex items-center justify-between gap-2 rounded-xl border border-[var(--border)] bg-[var(--surface-sunken)] px-3 py-2 text-xs text-[var(--muted)]">
          <span>Sign in to join the chat.</span>
          <Link
            href="/login"
            className="shrink-0 rounded-lg bg-[var(--primary)] px-2.5 py-1 text-[11px] font-semibold text-[var(--on-primary)] hover:bg-[var(--primary-hover)]"
          >
            Sign in
          </Link>
        </div>
      ) : (
        <form onSubmit={handleSend} className="mt-3 space-y-1.5">
          <div className="flex gap-2">
            <label htmlFor="chat-input" className="sr-only">
              Chat message
            </label>
            <input
              id="chat-input"
              type="text"
              value={text}
              maxLength={MAX_CHAT_LEN}
              onChange={(e) => setText(e.target.value)}
              placeholder="Cheer on the match…"
              className="min-w-0 flex-1 rounded-xl border border-[var(--border-strong)] bg-[var(--surface-sunken)] px-3 py-2 text-xs text-[var(--text)] placeholder:text-[var(--placeholder)] focus:border-[var(--primary)]"
            />
            <button
              type="submit"
              disabled={sending || !text.trim()}
              aria-label="Send message"
              className="inline-flex shrink-0 items-center justify-center rounded-xl bg-[var(--primary)] px-3 py-2 text-[var(--on-primary)] transition hover:bg-[var(--primary-hover)] disabled:opacity-50"
            >
              {sending ? (
                <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" />
              ) : (
                <Send className="h-4 w-4" aria-hidden="true" />
              )}
            </button>
          </div>
          <div className="flex items-center justify-between gap-2 text-[10px]">
            <span role="alert" className="truncate text-[var(--live-text)]">
              {error}
            </span>
            <span className="shrink-0 font-mono text-[var(--muted)]">
              {text.length}/{MAX_CHAT_LEN}
            </span>
          </div>
        </form>
      )}
    </section>
  );
}
