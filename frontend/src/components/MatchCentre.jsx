"use client";

import Link from "next/link";
import { useCallback, useEffect, useRef, useState } from "react";
import { AlertCircle, ArrowLeft, RefreshCw, WifiOff } from "lucide-react";
import AppHeader from "@/components/AppHeader";
import AskMatchPanel from "@/components/AskMatchPanel";
import BallFeedPanel from "@/components/BallFeedPanel";
import ChatPanel from "@/components/ChatPanel";
import FullScorecardPanel from "@/components/FullScorecardPanel";
import InningsSummaryPanel from "@/components/InningsSummaryPanel";
import LeaderboardPanel from "@/components/LeaderboardPanel";
import PredictionsPanel from "@/components/PredictionsPanel";
import ScoreboardPanel from "@/components/ScoreboardPanel";
import { api } from "@/lib/api";
import { loadAuth } from "@/lib/auth";
import { connectMatchStream } from "@/lib/ws";

const MOBILE_TABS = [
  { id: "live", label: "Live" },
  { id: "scorecard", label: "Scorecard" },
  { id: "predict", label: "Predict" },
  { id: "chat", label: "Chat" },
  { id: "ask", label: "Ask AI" }
];

const DESKTOP_TABS = [
  { id: "live", label: "Match Centre" },
  { id: "scorecard", label: "Scorecard" }
];

/**
 * Full real-time match centre page shell.
 * First loads scorecard snapshot (including lastSeq), recent balls, leaderboard, and summaries,
 * then opens WS /ws?matchId=<id>&since=<lastSeq> with exponential backoff and deduplication.
 *
 * @param {{matchId: string}} props
 */
export default function MatchCentre({ matchId }) {
  const [user, setUser] = useState(null);
  const [scorecard, setScorecard] = useState(null);
  const [fullScorecard, setFullScorecard] = useState(null);
  const [fullScorecardLoading, setFullScorecardLoading] = useState(false);
  const [fullScorecardError, setFullScorecardError] = useState("");
  const [balls, setBalls] = useState([]);
  const [commentaryMap, setCommentaryMap] = useState({});
  const [leaderboard, setLeaderboard] = useState([]);
  const [summaries, setSummaries] = useState([]);
  const [chatMessages, setChatMessages] = useState([]);
  const [flashEvent, setFlashEvent] = useState(null);
  const [wsStatus, setWsStatus] = useState("connecting");
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [activeTab, setActiveTab] = useState("live");
  const [desktopView, setDesktopView] = useState("live");
  const [isDesktop, setIsDesktop] = useState(true);
  const desktopTabRefs = useRef({});
  const mobileTabRefs = useRef({});

  const streamRef = useRef(null);
  const flashTimerRef = useRef(null);
  const refreshTimerRef = useRef(null);
  const seenChatIdsRef = useRef(new Set());
  const prevWsStatusRef = useRef("connecting");
  const lastSeqRef = useRef(0);
  const currentRunIdRef = useRef(null);

  useEffect(() => {
    const mq = window.matchMedia("(min-width: 1024px)");
    const syncViewport = () => setIsDesktop(mq.matches);
    syncViewport();
    mq.addEventListener("change", syncViewport);
    return () => mq.removeEventListener("change", syncViewport);
  }, []);

  const syncRunId = useCallback((nextRunId) => {
    if (!nextRunId) return;
    if (currentRunIdRef.current && currentRunIdRef.current !== nextRunId) {
      // Clear summaries belonging to the previous run as soon as a new run starts.
      setSummaries((prev) => prev.filter((s) => s.runId === nextRunId));
    }
    currentRunIdRef.current = nextRunId;
  }, []);

  useEffect(() => {
    const syncAuth = () => setUser(loadAuth().user);
    syncAuth();
    window.addEventListener("krikbuzz-auth-change", syncAuth);
    window.addEventListener("storage", syncAuth);
    return () => {
      window.removeEventListener("krikbuzz-auth-change", syncAuth);
      window.removeEventListener("storage", syncAuth);
    };
  }, []);

  const refreshFullScorecard = useCallback(async (showSpinner = false) => {
    if (showSpinner) {
      setFullScorecardLoading(true);
      setFullScorecardError("");
    }
    try {
      const fsc = await api.getFullScorecard(matchId);
      setFullScorecard(fsc);
      setFullScorecardError("");
    } catch (err) {
      if (showSpinner) {
        setFullScorecardError(err?.message || "Could not load full scorecard.");
      }
    } finally {
      if (showSpinner) setFullScorecardLoading(false);
    }
  }, [matchId]);

  const refreshScorecard = useCallback(async () => {
    try {
      const [sc, fsc] = await Promise.all([
        api.getScorecard(matchId),
        api.getFullScorecard(matchId).catch(() => null)
      ]);
      syncRunId(sc.runId);
      setScorecard(sc);
      if (fsc) {
        setFullScorecard(fsc);
        setFullScorecardError("");
      }
      if (typeof sc.lastSeq === "number" && sc.lastSeq > lastSeqRef.current) {
        lastSeqRef.current = sc.lastSeq;
      }
    } catch {
      // Keep last known scorecard on transient refresh failure.
    }
  }, [matchId, syncRunId]);

  const scheduleScorecardRefresh = useCallback(() => {
    if (refreshTimerRef.current !== null) return;
    refreshTimerRef.current = window.setTimeout(() => {
      refreshTimerRef.current = null;
      refreshScorecard();
    }, 120);
  }, [refreshScorecard]);

  const handleRealtimeEvent = useCallback(
    (msg) => {
      if (msg.type === "ball" && typeof msg.seq === "number") {
        if (msg.runId) {
          syncRunId(msg.runId);
        }
        lastSeqRef.current = Math.max(lastSeqRef.current, msg.seq);
        setBalls((prev) => {
          if (prev.some((b) => b.seq === msg.seq)) return prev;
          return [msg, ...prev].slice(0, 60);
        });

        let label = null;
        if (msg.wicket) label = "WICKET";
        else if (msg.runsBat === 6 && (msg.extraType === "NONE" || msg.extraType === "NO_BALL")) label = "SIX";
        else if (msg.runsBat === 4 && (msg.extraType === "NONE" || msg.extraType === "NO_BALL")) label = "FOUR";

        if (label) {
          setFlashEvent({ seq: msg.seq, label });
          if (flashTimerRef.current !== null) window.clearTimeout(flashTimerRef.current);
          flashTimerRef.current = window.setTimeout(() => {
            setFlashEvent(null);
            flashTimerRef.current = null;
          }, 2600);
        }

        scheduleScorecardRefresh();
        return;
      }

      if (msg.type === "commentary" && typeof msg.seq === "number" && typeof msg.text === "string") {
        setCommentaryMap((prev) => ({ ...prev, [msg.seq]: msg.text }));
        return;
      }

      if (msg.type === "leaderboard" && Array.isArray(msg.entries)) {
        setLeaderboard(msg.entries);
        return;
      }

      if (msg.type === "chat" && msg.id) {
        if (seenChatIdsRef.current.has(msg.id)) return;
        seenChatIdsRef.current.add(msg.id);
        setChatMessages((prev) => [...prev.slice(-99), msg]);
        return;
      }

      if (msg.type === "summary" && msg.runId && typeof msg.innings === "number") {
        if (currentRunIdRef.current && msg.runId !== currentRunIdRef.current) {
          return;
        }
        setSummaries((prev) => {
          const exists = prev.some((s) => s.runId === msg.runId && s.innings === msg.innings);
          if (exists) return prev;
          return [...prev, msg].sort((a, b) => a.innings - b.innings);
        });
      }
    },
    [scheduleScorecardRefresh, syncRunId]
  );

  const reloadChatHistory = useCallback(async () => {
    try {
      const chatRes = await api.getChatHistory(matchId, 50);
      const loadedChat = Array.isArray(chatRes?.messages) ? chatRes.messages : [];
      if (loadedChat.length === 0) return;
      setChatMessages((prev) => {
        const byId = new Map();
        for (const m of prev) {
          if (m && m.id) byId.set(m.id, m);
        }
        for (const m of loadedChat) {
          if (m && m.id && !byId.has(m.id)) {
            byId.set(m.id, m);
          }
        }
        const merged = Array.from(byId.values()).sort((a, b) => {
          const ta = Date.parse(a.createdAt || "") || 0;
          const tb = Date.parse(b.createdAt || "") || 0;
          if (ta !== tb) return ta - tb;
          return String(a.id).localeCompare(String(b.id));
        });
        const seen = new Set();
        for (const m of merged) {
          if (m && m.id) seen.add(m.id);
        }
        seenChatIdsRef.current = seen;
        return merged.slice(-100);
      });
    } catch {
      // Keep existing chat messages if history reload transiently fails.
    }
  }, [matchId]);

  const handleWsStatus = useCallback(
    (status) => {
      const prev = prevWsStatusRef.current;
      prevWsStatusRef.current = status;
      setWsStatus(status);
      // Reload missed chat messages after a reconnect transition (initial load uses bootstrap).
      if (status === "live" && prev === "reconnecting") {
        reloadChatHistory();
      }
    },
    [reloadChatHistory]
  );

  const bootstrap = useCallback(async () => {
    setLoading(true);
    setError("");
    prevWsStatusRef.current = "connecting";
    if (streamRef.current) {
      streamRef.current.close();
      streamRef.current = null;
    }

    try {
      // 1. Fetch scorecard snapshot first to anchor lastSeq and current runId.
      const sc = await api.getScorecard(matchId);
      currentRunIdRef.current = sc.runId || null;
      setScorecard(sc);
      const anchorSeq = Number(sc.lastSeq) || 0;
      lastSeqRef.current = anchorSeq;

      // 2. Fetch recent balls, commentary, chat history, leaderboard, summaries, and full scorecard in parallel.
      const historySince = Math.max(0, anchorSeq - 30);
      const [ballsRes, commentaryRes, chatRes, lbRes, sumRes, fullScRes] = await Promise.all([
        api.getBallsSince(matchId, historySince).catch(() => ({ balls: [] })),
        api.getCommentarySince(matchId, historySince, 60).catch(() => ({ commentary: [] })),
        api.getChatHistory(matchId, 50).catch(() => ({ messages: [] })),
        api.getLeaderboard(matchId).catch(() => ({ entries: [] })),
        api.getSummaries(matchId).catch(() => ({ summaries: [] })),
        api.getFullScorecard(matchId).catch(() => null)
      ]);
      if (fullScRes) {
        setFullScorecard(fullScRes);
        setFullScorecardError("");
      }

      const loadedBalls = Array.isArray(ballsRes?.balls) ? [...ballsRes.balls].reverse() : [];
      setBalls(loadedBalls.slice(0, 60));

      const restoredCommentary = {};
      if (Array.isArray(commentaryRes?.commentary)) {
        for (const item of commentaryRes.commentary) {
          if (item && typeof item.seq === "number" && typeof item.text === "string") {
            restoredCommentary[item.seq] = item.text;
          }
        }
      }
      setCommentaryMap((prev) => ({ ...restoredCommentary, ...prev }));

      const loadedChat = Array.isArray(chatRes?.messages) ? chatRes.messages : [];
      const seen = new Set();
      for (const m of loadedChat) {
        if (m && m.id) seen.add(m.id);
      }
      seenChatIdsRef.current = seen;
      setChatMessages(loadedChat.slice(-100));

      setLeaderboard(Array.isArray(lbRes?.entries) ? lbRes.entries : []);
      const rawSummaries = Array.isArray(sumRes?.summaries) ? sumRes.summaries : [];
      setSummaries(sc.runId ? rawSummaries.filter((s) => s.runId === sc.runId) : rawSummaries);
      setLoading(false);

      // 3. Connect WebSocket starting strictly from lastSeq.
      streamRef.current = connectMatchStream({
        matchId,
        initialSince: anchorSeq,
        onStatus: handleWsStatus,
        onEvent: handleRealtimeEvent
      });
    } catch (err) {
      setError(err?.message || "Failed to load match centre.");
      setLoading(false);
    }
  }, [matchId, handleRealtimeEvent, handleWsStatus]);

  useEffect(() => {
    bootstrap();
    return () => {
      if (streamRef.current) streamRef.current.close();
      if (flashTimerRef.current !== null) window.clearTimeout(flashTimerRef.current);
      if (refreshTimerRef.current !== null) window.clearTimeout(refreshTimerRef.current);
    };
  }, [bootstrap]);

  return (
    <div className="min-h-screen bg-[var(--bg)] text-[var(--text)]">
      <AppHeader showBackToMatches />

      <main className="mx-auto max-w-6xl px-3 py-4 sm:px-5 sm:py-6">
        <div className="mb-3 flex items-center justify-between gap-2">
          <Link
            href="/"
            className="inline-flex items-center gap-1 rounded-lg px-2 py-1 text-xs font-medium text-[var(--muted)] transition hover:bg-[var(--surface-sunken)] hover:text-[var(--text)]"
          >
            <ArrowLeft className="h-3.5 w-3.5" aria-hidden="true" />
            All matches
          </Link>
          <button
            type="button"
            onClick={bootstrap}
            className="inline-flex items-center gap-1 rounded-lg border border-[var(--border)] bg-[var(--surface)] px-2.5 py-1 text-[11px] font-medium text-[var(--muted)] transition hover:border-[var(--primary-border)] hover:text-[var(--text)]"
          >
            <RefreshCw className={`h-3 w-3 ${loading ? "animate-spin" : ""}`} aria-hidden="true" />
            Sync
          </button>
        </div>

        {wsStatus === "reconnecting" && (
          <div
            role="status"
            aria-live="polite"
            className="mb-3 flex items-center gap-2 rounded-xl border border-[var(--amber-border)] bg-[var(--amber-soft)] px-3 py-2 text-xs text-[var(--amber-text)]"
          >
            <WifiOff className="h-4 w-4 shrink-0" aria-hidden="true" />
            Connection lost — reconnecting with automatic replay from ball #{lastSeqRef.current}…
          </div>
        )}

        {loading && (
          <div className="space-y-4" aria-label="Loading match centre">
            <div className="h-52 animate-pulse rounded-2xl border border-[var(--border)] bg-[var(--surface)]" />
            <div className="grid gap-4 lg:grid-cols-3">
              <div className="h-72 animate-pulse rounded-2xl border border-[var(--border)] bg-[var(--surface)] lg:col-span-2" />
              <div className="h-72 animate-pulse rounded-2xl border border-[var(--border)] bg-[var(--surface)]" />
            </div>
          </div>
        )}

        {!loading && error && (
          <div
            role="alert"
            className="rounded-2xl border border-[var(--live-border)] bg-[var(--live-soft)] p-6 text-center text-sm text-[var(--live-text)]"
          >
            <AlertCircle className="mx-auto h-6 w-6" aria-hidden="true" />
            <p className="mt-2 font-semibold">Unable to load match</p>
            <p className="mt-1 text-xs opacity-90">{error}</p>
            <button
              type="button"
              onClick={bootstrap}
              className="mt-4 rounded-lg border border-[var(--live-border)] bg-[var(--surface)] px-4 py-1.5 text-xs font-semibold text-[var(--live-text)] hover:opacity-90"
            >
              Retry
            </button>
          </div>
        )}

        {!loading && !error && scorecard && (
          <div className="space-y-4">
            <ScoreboardPanel
              scorecard={scorecard}
              wsStatus={wsStatus}
              flashEvent={flashEvent}
            />

            {/* Desktop view toggle (visible >= lg) */}
            <div
              role="tablist"
              aria-label="Desktop match views"
              className="hidden gap-1 rounded-xl border border-[var(--border)] bg-[var(--surface)] p-1 lg:inline-flex"
            >
              {DESKTOP_TABS.map((t, idx) => {
                const selected = desktopView === t.id;
                return (
                  <button
                    key={t.id}
                    ref={(el) => {
                      desktopTabRefs.current[t.id] = el;
                    }}
                    id={`desktop-tab-${t.id}`}
                    type="button"
                    role="tab"
                    aria-selected={selected}
                    tabIndex={selected ? 0 : -1}
                    onClick={() => {
                      setDesktopView(t.id);
                      if (t.id === "scorecard" && !fullScorecard) {
                        refreshFullScorecard(true);
                      }
                    }}
                    onKeyDown={(e) => {
                      let next = null;
                      if (e.key === "ArrowRight") next = (idx + 1) % DESKTOP_TABS.length;
                      else if (e.key === "ArrowLeft") next = (idx - 1 + DESKTOP_TABS.length) % DESKTOP_TABS.length;
                      else if (e.key === "Home") next = 0;
                      else if (e.key === "End") next = DESKTOP_TABS.length - 1;
                      if (next === null) return;
                      e.preventDefault();
                      const target = DESKTOP_TABS[next];
                      setDesktopView(target.id);
                      if (target.id === "scorecard" && !fullScorecard) {
                        refreshFullScorecard(true);
                      }
                      desktopTabRefs.current[target.id]?.focus();
                    }}
                    className={`rounded-lg px-4 py-1.5 text-xs font-semibold transition ${
                      selected
                        ? "bg-[var(--primary)] text-[var(--on-primary)]"
                        : "text-[var(--muted)] hover:bg-[var(--surface-sunken)] hover:text-[var(--text)]"
                    }`}
                  >
                    {t.label}
                  </button>
                );
              })}
            </div>

            {/* Mobile-first section tabs (visible < lg) */}
            <div
              role="tablist"
              aria-label="Match centre sections"
              className="kb-scroll flex gap-1 overflow-x-auto rounded-xl border border-[var(--border)] bg-[var(--surface)] p-1 lg:hidden"
            >
              {MOBILE_TABS.map((t, idx) => {
                const selected = activeTab === t.id;
                return (
                  <button
                    key={t.id}
                    ref={(el) => {
                      mobileTabRefs.current[t.id] = el;
                    }}
                    id={`mobile-tab-${t.id}`}
                    type="button"
                    role="tab"
                    aria-selected={selected}
                    tabIndex={selected ? 0 : -1}
                    onClick={() => {
                      setActiveTab(t.id);
                      if (t.id === "scorecard" && !fullScorecard) {
                        refreshFullScorecard(true);
                      }
                    }}
                    onKeyDown={(e) => {
                      let next = null;
                      if (e.key === "ArrowRight") next = (idx + 1) % MOBILE_TABS.length;
                      else if (e.key === "ArrowLeft") next = (idx - 1 + MOBILE_TABS.length) % MOBILE_TABS.length;
                      else if (e.key === "Home") next = 0;
                      else if (e.key === "End") next = MOBILE_TABS.length - 1;
                      if (next === null) return;
                      e.preventDefault();
                      const target = MOBILE_TABS[next];
                      setActiveTab(target.id);
                      if (target.id === "scorecard" && !fullScorecard) {
                        refreshFullScorecard(true);
                      }
                      mobileTabRefs.current[target.id]?.focus();
                    }}
                    className={`shrink-0 whitespace-nowrap rounded-lg px-2.5 py-2 text-[11px] font-semibold transition sm:flex-1 sm:text-xs ${
                      selected
                        ? "bg-[var(--primary)] text-[var(--on-primary)]"
                        : "text-[var(--muted)] hover:text-[var(--text)]"
                    }`}
                  >
                    {t.label}
                  </button>
                );
              })}
            </div>

            {/* Full Scorecard view (mobile Scorecard tab OR desktop Scorecard tab) */}
            {(isDesktop ? desktopView === "scorecard" : activeTab === "scorecard") && (
              <FullScorecardPanel
                fullScorecard={fullScorecard}
                loading={fullScorecardLoading}
                error={fullScorecardError}
                onRetry={() => refreshFullScorecard(true)}
              />
            )}

            {/* Responsive layout: single tab on mobile, 2-column dashboard on desktop */}
            <div className={`grid gap-4 lg:grid-cols-12 ${desktopView === "scorecard" ? "lg:hidden" : ""}`}>
              <div className={`space-y-4 lg:col-span-7 ${activeTab === "live" ? "block" : "hidden lg:block"}`}>
                <InningsSummaryPanel summaries={summaries} />
                <BallFeedPanel
                  balls={balls}
                  commentaryMap={commentaryMap}
                  visible={isDesktop ? desktopView === "live" : activeTab === "live"}
                />
              </div>

              <div className="space-y-4 lg:col-span-5">
                <div className={`space-y-4 ${activeTab === "predict" ? "block" : "hidden lg:block"}`}>
                  <PredictionsPanel
                    matchId={matchId}
                    scorecard={scorecard}
                    latestBall={balls[0] || null}
                    user={user}
                  />
                  <LeaderboardPanel
                    entries={leaderboard}
                    currentUserId={user?.id}
                    visible={isDesktop ? desktopView === "live" : activeTab === "predict"}
                  />
                </div>

                <div className={activeTab === "ask" ? "block" : "hidden lg:block"}>
                  <AskMatchPanel matchId={matchId} user={user} />
                </div>

                <div className={activeTab === "chat" ? "block" : "hidden lg:block"}>
                  <ChatPanel matchId={matchId} messages={chatMessages} user={user} />
                </div>
              </div>
            </div>
          </div>
        )}
      </main>
    </div>
  );
}
