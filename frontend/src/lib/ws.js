/**
 * Resolves the WebSocket URL for a match and optional last seen sequence number.
 * @param {string} matchId
 * @param {number|null|undefined} since
 * @returns {string}
 */
export function buildMatchWsUrl(matchId, since) {
  const configured = (process.env.NEXT_PUBLIC_WS_BASE_URL || "").replace(/\/+$/, "");
  let base;
  if (configured) {
    base = configured;
  } else if (typeof window !== "undefined") {
    const protocol = window.location.protocol === "https:" ? "wss:" : "ws:";
    base = `${protocol}//${window.location.host}`;
  } else {
    base = "ws://localhost:8080";
  }
  const params = new URLSearchParams({ matchId });
  if (typeof since === "number" && Number.isFinite(since) && since >= 0) {
    params.set("since", String(Math.floor(since)));
  }
  return `${base}/ws?${params.toString()}`;
}

/**
 * Manages a reconnecting read-only WebSocket connection for a single match:
 * - sends last seen seq on every connect/reconnect (`since=<lastSeq>`)
 * - deduplicates balls client-side (ignores `seq <= lastSeq`)
 * - uses exponential backoff with jitter (500ms -> 15s cap)
 *
 * @param {Object} opts
 * @param {string} opts.matchId
 * @param {number} opts.initialSince
 * @param {(status: "connecting"|"live"|"reconnecting"|"closed") => void} opts.onStatus
 * @param {(event: any) => void} opts.onEvent
 * @returns {{ close: () => void, getLastSeq: () => number }}
 */
export function connectMatchStream({ matchId, initialSince = 0, onStatus, onEvent }) {
  let closedByCaller = false;
  let lastSeq = Math.max(0, Number(initialSince) || 0);
  let attempt = 0;
  let socket = null;
  let retryTimer = null;

  function scheduleReconnect() {
    if (closedByCaller) return;
    attempt += 1;
    const baseDelay = Math.min(15000, 500 * Math.pow(1.8, Math.min(attempt, 8)));
    const jitter = Math.floor(Math.random() * 400);
    onStatus("reconnecting");
    retryTimer = window.setTimeout(() => {
      retryTimer = null;
      open();
    }, baseDelay + jitter);
  }

  function open() {
    if (closedByCaller) return;
    onStatus(attempt === 0 ? "connecting" : "reconnecting");
    const url = buildMatchWsUrl(matchId, lastSeq);
    try {
      socket = new WebSocket(url);
    } catch {
      scheduleReconnect();
      return;
    }

    socket.onopen = () => {
      attempt = 0;
      onStatus("live");
    };

    socket.onmessage = (ev) => {
      let msg;
      try {
        msg = JSON.parse(ev.data);
      } catch {
        return;
      }
      if (!msg || typeof msg !== "object" || typeof msg.type !== "string") return;

      if (msg.type === "ball" && typeof msg.seq === "number") {
        // Ignore duplicate or older balls on reconnect/replay.
        if (msg.seq <= lastSeq) return;
        lastSeq = msg.seq;
      }
      onEvent(msg);
    };

    socket.onerror = () => {
      // onclose handles backoff reconnect.
    };

    socket.onclose = (ev) => {
      if (closedByCaller) {
        onStatus("closed");
        return;
      }
      // Match not found or invalid param: do not retry endlessly.
      if (ev.code === 4003 || ev.code === 4004) {
        onStatus("closed");
        return;
      }
      scheduleReconnect();
    };
  }

  open();

  return {
    close() {
      closedByCaller = true;
      if (retryTimer !== null) {
        window.clearTimeout(retryTimer);
        retryTimer = null;
      }
      if (socket) {
        try {
          socket.close();
        } catch {
          // ignore
        }
      }
      onStatus("closed");
    },
    getLastSeq() {
      return lastSeq;
    }
  };
}
