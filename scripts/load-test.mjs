#!/usr/bin/env node
/**
 * 50-client WebSocket load test + reconnect-with-since verification for Krikbuzz Live.
 *
 * Clock calibration:
 *   Estimates local-vs-server clock offset by probing the target server's HTTP `Date`
 *   second rollover 3 times (median + uncertainty). For sub-10ms accuracy, run on an
 *   NTP-synchronized host in the same region as the server.
 *
 * Usage:
 *   node scripts/load-test.mjs [baseUrl]
 *   CLIENTS=50 DURATION_SEC=60 RECONNECT_COUNT=5 node scripts/load-test.mjs https://your-app.example.com
 */

const rawBase = process.argv[2] || process.env.BASE_URL || "https://krikbuzz-app-production.up.railway.app";
const BASE = rawBase.replace(/\/+$/, "");
const WS_URL = `${BASE.replace(/^http/i, "ws")}/ws?matchId=demo`;
const CLIENT_COUNT = Number(process.env.CLIENTS || 50);
const DURATION_SEC = Number(process.env.DURATION_SEC || 60);
const RECONNECT_COUNT = Math.min(CLIENT_COUNT, Number(process.env.RECONNECT_COUNT || 5));

async function probeOffsetOnce() {
  let prev = null;
  for (let i = 0; i < 60; i++) {
    const t0 = Date.now();
    const res = await fetch(`${BASE}/api/health`, { cache: "no-store" });
    const t1 = Date.now();
    const dateHdr = res.headers.get("date");
    const secMs = dateHdr ? Date.parse(dateHdr) : NaN;
    const mid = (t0 + t1) / 2;
    if (prev !== null && Number.isFinite(secMs) && secMs > prev.secMs) {
      return {
        offsetMs: ((prev.mid + mid) / 2) - secMs,
        uncertaintyMs: Math.round((mid - prev.mid) / 2 + (t1 - t0) / 2)
      };
    }
    prev = { secMs, mid };
    await new Promise((r) => setTimeout(r, 40));
  }
  return { offsetMs: 0, uncertaintyMs: -1 };
}

async function calibrateClock() {
  const samples = [];
  for (let i = 0; i < 3; i++) {
    samples.push(await probeOffsetOnce());
  }
  samples.sort((a, b) => a.offsetMs - b.offsetMs);
  return {
    method: "HTTP Date second-boundary median (3 probes)",
    clockSkewMs: Math.round(samples[1].offsetMs),
    uncertaintyMs: samples[1].uncertaintyMs
  };
}

function attachClient(rec, since, clockSkewMs, onOpen) {
  const url = since != null ? `${WS_URL}&since=${since}` : WS_URL;
  const ws = new WebSocket(url);
  rec.ws = ws;
  rec.intentional = false;
  ws.onopen = () => onOpen && onOpen();
  ws.onmessage = (ev) => {
    const recvMs = Date.now();
    let msg;
    try {
      msg = JSON.parse(ev.data);
    } catch {
      return;
    }
    if (msg.type !== "ball") return;
    if (rec.seen.has(msg.seq)) {
      rec.dups.push(msg.seq);
      return;
    }
    rec.seen.add(msg.seq);
    if (msg.seq > rec.lastSeq) rec.lastSeq = msg.seq;
    const serverMs = Date.parse(msg.timestamp);
    rec.events.push({ seq: msg.seq, recvMs, serverMs, adjDelayMs: (recvMs - clockSkewMs) - serverMs });
  };
  ws.onerror = () => {
    rec.errors++;
  };
  ws.onclose = () => {
    if (!rec.intentional) rec.unexpectedCloses++;
  };
}

async function main() {
  const calStart = await calibrateClock();
  console.log(`Target: ${WS_URL}`);
  console.log(`Clock sync: ${calStart.method} | skew=${calStart.clockSkewMs}ms ±${calStart.uncertaintyMs}ms`);

  const clients = [];
  let opened = 0;
  let settledStartMs = null;

  await new Promise((resolve, reject) => {
    const timeout = setTimeout(() => reject(new Error(`Only ${opened}/${CLIENT_COUNT} connected`)), 25000);
    for (let i = 0; i < CLIENT_COUNT; i++) {
      const rec = {
        id: i, ws: null, events: [], seen: new Set(), dups: [],
        lastSeq: 0, errors: 0, unexpectedCloses: 0, intentional: false,
        reconnected: false, reconnectFromSeq: null
      };
      clients.push(rec);
      attachClient(rec, null, calStart.clockSkewMs, () => {
        opened++;
        if (opened === CLIENT_COUNT) {
          settledStartMs = Date.now();
          clearTimeout(timeout);
          resolve();
        }
      });
    }
  });

  console.log(`All ${CLIENT_COUNT} clients connected. Running ${DURATION_SEC}s with ${RECONNECT_COUNT} mid-run reconnects...`);

  // Mid-run reconnect check: disconnect RECONNECT_COUNT clients for ~6 seconds, then reconnect with since=lastSeq
  const reconnectAtMs = Math.max(10_000, Math.floor(DURATION_SEC * 350));
  const downMs = 6_000;
  await new Promise((r) => setTimeout(r, reconnectAtMs));

  const reconnecting = clients.slice(0, RECONNECT_COUNT);
  for (const c of reconnecting) {
    c.reconnected = true;
    c.reconnectFromSeq = c.lastSeq;
    c.intentional = true;
    c.ws.close();
  }
  await new Promise((r) => setTimeout(r, downMs));
  await Promise.all(reconnecting.map((c) => new Promise((resolve, reject) => {
    const t = setTimeout(() => reject(new Error(`Reconnect timeout client=${c.id}`)), 10000);
    attachClient(c, c.reconnectFromSeq, calStart.clockSkewMs, () => {
      clearTimeout(t);
      resolve();
    });
  })));

  const remainingMs = Math.max(10_000, DURATION_SEC * 1000 - reconnectAtMs - downMs);
  await new Promise((r) => setTimeout(r, remainingMs));

  const windowEndMs = Date.now();
  for (const c of clients) {
    c.intentional = true;
    c.ws.close();
  }
  await new Promise((r) => setTimeout(r, 1500));

  const minServer = (settledStartMs - calStart.clockSkewMs) + 500;
  const maxServer = (windowEndMs - calStart.clockSkewMs) - 1500;

  // Determine exact expected seq range from steady (non-reconnecting) clients
  const seqSet = new Set();
  for (const c of clients) {
    if (c.reconnected) continue;
    for (const e of c.events) {
      if (e.serverMs >= minServer && e.serverMs <= maxServer) seqSet.add(e.seq);
    }
  }
  const expectedSeqs = [...seqSet].sort((a, b) => a - b);

  let steadyMissed = 0;
  let reconnectMissed = 0;
  let totalDups = 0;
  let reconnectDups = 0;
  let errors = 0;
  let unexpectedCloses = 0;
  const steadyDelays = [];
  const over1s = [];

  for (const c of clients) {
    errors += c.errors;
    unexpectedCloses += c.unexpectedCloses;
    totalDups += c.dups.length;
    if (c.reconnected) reconnectDups += c.dups.length;
  }

  for (const seq of expectedSeqs) {
    const perSeqDelays = [];
    for (const c of clients) {
      const e = c.events.find((x) => x.seq === seq);
      if (!e) {
        if (c.reconnected) reconnectMissed++;
        else steadyMissed++;
      } else if (!c.reconnected) {
        steadyDelays.push(e.adjDelayMs);
        perSeqDelays.push(e.adjDelayMs);
      }
    }
    if (perSeqDelays.length) {
      perSeqDelays.sort((a, b) => a - b);
      const maxAdj = Math.round(perSeqDelays[perSeqDelays.length - 1]);
      if (maxAdj > 1000) {
        over1s.push({
          seq,
          p50Adj: Math.round(perSeqDelays[Math.floor(perSeqDelays.length * 0.5)]),
          maxAdj
        });
      }
    }
  }

  steadyDelays.sort((a, b) => a - b);
  const report = {
    clients: CLIENT_COUNT,
    durationSec: DURATION_SEC,
    reconnectedClients: RECONNECT_COUNT,
    clockSync: calStart,
    expectedBalls: expectedSeqs.length,
    seqRange: expectedSeqs.length ? `${expectedSeqs[0]}..${expectedSeqs[expectedSeqs.length - 1]}` : "none",
    steadyExpectedDeliveries: (CLIENT_COUNT - RECONNECT_COUNT) * expectedSeqs.length,
    steadyMissed,
    reconnectExpectedDeliveries: RECONNECT_COUNT * expectedSeqs.length,
    reconnectMissed,
    totalMissed: steadyMissed + reconnectMissed,
    duplicates: totalDups,
    reconnectDuplicates: reconnectDups,
    errors,
    unexpectedCloses,
    p50AdjDelayMs: Math.round(steadyDelays[Math.floor(steadyDelays.length * 0.5)] ?? 0),
    p95AdjDelayMs: Math.round(steadyDelays[Math.floor(steadyDelays.length * 0.95)] ?? 0),
    p99AdjDelayMs: Math.round(steadyDelays[Math.floor(steadyDelays.length * 0.99)] ?? 0),
    worstAdjDelayMs: Math.round(steadyDelays[steadyDelays.length - 1] ?? 0),
    ballsOver1sCount: over1s.length,
    ballsOver1s: over1s
  };

  console.log(JSON.stringify(report, null, 2));
  process.exit(report.totalMissed === 0 && report.duplicates === 0 ? 0 : 1);
}

main().catch((err) => {
  console.error("Load test failed:", err);
  process.exit(1);
});
