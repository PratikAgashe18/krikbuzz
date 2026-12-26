# Architecture — Krikbuzz Live

Krikbuzz Live is a single-image, same-origin real-time cricket match centre: Spring Boot 4.2.1 (Java 21) serves the Next.js 16 static export frontend (`output: "export"`), REST API (`/api/**`), and raw WebSocket stream (`/ws`).

---

## System Diagram

```mermaid
flowchart LR
    Client["Browser / Mobile (360px+ & Desktop)"] -->|"Static HTML/JS/CSS + REST /api/**"| Edge["Railway Edge / Nginx LB (Compose)"]
    Client <-->|"WS /ws?matchId=demo&since=lastSeq"| Edge
    Edge --> App1["Spring Boot App Instance 1"]
    Edge --> App2["Spring Boot App Instance 2"]
    App1 <-->|"SELECT FOR UPDATE / JPA / Flyway"| PG[("PostgreSQL 17/18")]
    App2 <-->|"SELECT FOR UPDATE / JPA / Flyway"| PG
    App1 <-->|"Leader Lock / Presence / Rate Limits / Pub-Sub"| Redis[("Redis 7/8")]
    App2 <-->|"Leader Lock / Presence / Rate Limits / Pub-Sub"| Redis
    App1 -.->|"Moderation, Ask, Commentary, Summary"| LLM["Gemini (gemini-3.5-flash-lite)"]
```

---

## Realtime Ball & Replay Flow

```mermaid
sequenceDiagram
    participant Sim as Leader Simulator
    participant DB as PostgreSQL
    participant Redis as Redis Pub/Sub
    participant Hub as RealtimeHub
    participant WS as Client (WS /ws)

    Sim->>DB: SELECT matches FOR UPDATE + INSERT ball (last_seq+1)
    DB-->>Sim: COMMIT
    Sim->>Redis: afterCommit publish {"type":"ball","seq":N,...}
    Sim-->>Sim: Enqueue async commentary & innings summary (bounded queues)
    Redis->>Hub: onMessage(krikbuzz:match:demo)
    Hub->>WS: Non-blocking FIFO virtual-thread send
    Note over WS,Hub: On reconnect: GET /scorecard (lastSeq) -> WS ?since=lastSeq
    WS->>Hub: Connect with since=S
    Hub->>Hub: Register in replay mode (buffer live balls)
    Hub->>DB: Paginated SELECT seq > S (batch 200)
    Hub->>WS: Stream missed balls in order
    Hub->>WS: Flush buffered live balls (skip seq <= lastSentBallSeq)
```

- **Gap recovery:** If Redis delivers `seq > lastSeenBallSeq + 1`, `RealtimeHub` reads the missing range from PostgreSQL before sending the newer ball.
- **Lost-message recovery:** A scheduled reconciliation sweep checks `matches.last_seq` every 3 s and replays any unbroadcast balls; pruned balls are skipped permanently.
- **Slow-client protection:** `ConcurrentWebSocketSessionDecorator` plus per-client bounded outbound byte queue (`131072` B) and send-time limit (`2000` ms) drops stalled clients (`SESSION_NOT_RELIABLE`) without delaying Redis or other fans.

---

## Data Model (from Flyway Migrations `V1`–`V9`)

```mermaid
erDiagram
    users ||--o{ predictions : places
    users ||--o{ prediction_scores : earns
    users ||--o{ user_scores : aggregates
    users ||--o{ chat_messages : posts
    matches ||--o{ match_runs : has
    matches ||--o{ balls : records
    matches ||--o{ predictions : scopes
    matches ||--o{ scored_overs : locks
    matches ||--o{ prediction_scores : scopes
    matches ||--o{ user_scores : scopes
    matches ||--o{ chat_messages : scopes
    matches ||--o{ innings_summaries : scopes
    match_runs ||--o{ balls : owns_cascade
    match_runs ||--o{ innings_summaries : owns_cascade
    predictions ||--o| prediction_scores : scored_by
```

| Migration | Table / Change | Key Columns & Constraints |
|---|---|---|
| `V1__users.sql` | `users` | `id UUID PK`, `email VARCHAR(255) NOT NULL UNIQUE`, `password_hash VARCHAR(255) NOT NULL`, `name VARCHAR(120) NOT NULL`, `role CHECK ('FAN','ADMIN')`, `created_at TIMESTAMPTZ`. Index: `idx_users_email`. |
| `V2__matches_and_runs.sql` | `matches` | `id VARCHAR(64) PK`, `title`, `team_a`, `team_b`, `status CHECK ('LIVE','BETWEEN_INNINGS','COMPLETED')`, `overs_limit CHECK (>0)`, `current_run_id UUID`, `run_number BIGINT`, `last_seq BIGINT` (monotonic, never reset), `innings CHECK (1,2)`, `current_over`, `ball_in_over`, `target_runs`, innings 1/2 runs/wickets/balls, `is_demo`, timestamps. Seeds `'demo'`. |
| `V2__matches_and_runs.sql` | `match_runs` | `run_id UUID PK`, `match_id FK->matches ON DELETE CASCADE`, `run_number`, `is_current`, `started_at`, `ended_at`, `UNIQUE (match_id, run_number)`. Partial index `idx_match_runs_current WHERE is_current = TRUE`. |
| `V3__balls.sql` | `balls` | `id UUID PK`, `match_id FK->matches ON DELETE CASCADE`, `run_id FK->match_runs ON DELETE CASCADE`, `seq BIGINT`, `innings CHECK (1,2)`, `over_num >= 1`, `ball_in_over >= 1`, `batter`, `bowler`, `non_striker`, `runs_bat >= 0`, `extras >= 0`, `extra_type CHECK ('NONE','WIDE','NO_BALL','BYE','LEG_BYE')`, `wicket`, `wicket_type`, `dismissed_batter`, `is_legal`, `ball_timestamp`, `commentary TEXT`, `created_at`, `UNIQUE (match_id, seq)`. |
| `V4__predictions_and_scores.sql` | `predictions` | `id UUID PK`, `user_id FK->users`, `match_id FK->matches`, `run_id UUID` (**no FK to `match_runs`** so pruning keeps history), `innings CHECK (1,2)`, `over_num >= 1`, `bucket CHECK ('0-5','6-10','11+')`, `UNIQUE (user_id, match_id, run_id, innings, over_num)`. |
| `V4__predictions_and_scores.sql` | `scored_overs` | `PK (match_id, run_id, innings, over_num)`, `actual_runs >= 0`, `actual_bucket CHECK ('0-5','6-10','11+')`, `scored_at`. Guarantees idempotent once-only scoring. |
| `V4__predictions_and_scores.sql` | `prediction_scores` | `id UUID PK`, `prediction_id UNIQUE FK->predictions`, `user_id`, `match_id`, `run_id UUID` (decoupled from pruning), `innings`, `over_num`, `predicted_bucket`, `actual_runs`, `actual_bucket`, `points CHECK (0,3,10)`, `scored_at`. |
| `V4__predictions_and_scores.sql` | `user_scores` | `PK (match_id, user_id)`, `total_points`, `exact_hits`, `adjacent_hits`, `predictions_scored`, `updated_at`. Index: `(match_id, total_points DESC, exact_hits DESC)`. |
| `V5__chat_messages.sql` | `chat_messages` | `id UUID PK`, `match_id FK->matches`, `user_id FK->users`, `user_name VARCHAR(120)`, `text`, `created_at`. Index: `(match_id, created_at DESC)`. |
| `V6__innings_summaries.sql` | `innings_summaries` | `id UUID PK`, `match_id FK->matches`, `run_id FK->match_runs ON DELETE CASCADE`, `innings CHECK (1,2)`, `runs >= 0`, `wickets >= 0`, `overs_display VARCHAR(16)`, `highlights_json TEXT`, `source CHECK ('LLM','TEMPLATE')`, `UNIQUE (match_id, run_id, innings)`. |
| `V7__users_email_normalized_unique.sql` | `users` | Normalizes existing emails with `LOWER(BTRIM(email))` and adds unique index `uq_users_email_normalized`. |
| `V8__demo_default_overs.sql` | `matches` | Updates demo match `overs_limit` from `5` to `20`. |
| `V9__chat_text_limit_300.sql` | `chat_messages` | Truncates rows > 300 chars and alters `text` column to `VARCHAR(300)`. |

### Retention & Sequence Invariants
- Pruning deletes old `match_runs` rows beyond `DEMO_RETAIN_RUNS` (default `20`), **never** deletes the current run, and cascades to `balls` and `innings_summaries`.
- `matches.last_seq` **never** resets across loops, restarts, or pruning.
- `predictions`, `scored_overs`, `prediction_scores`, and `user_scores` use plain `run_id UUID` (no cascading FK to `match_runs`) so earned points survive pruning forever.

---

## Additional Read Endpoints (UI Refresh Restore)
- `GET /api/matches/{id}/chat?limit=50` (public): returns `{"messages": [...]}` (`ChatMessageDto`, oldest-to-newest, `limit` `1..100`) from `chat_messages`. No `email` column exists and blocked (`422`) messages are never saved.
- `GET /api/matches/{id}/commentary?since=<seq>&limit=60` (public): returns `{"commentary": [{"seq", "text"}]}` ascending where `commentary IS NOT NULL` (`since >= 0`, `limit` `1..200`). Keeps `GET /api/matches/{id}/balls` fields unchanged.
- `MatchCentre.jsx` fetches both on `bootstrap()` alongside `balls`, `leaderboard`, and `summaries`, seeding `seenChatIdsRef` and merging `commentaryMap` to prevent duplicates with live WebSocket events. It also reloads `GET /api/matches/{id}/chat?limit=50` on reconnect (`reconnecting` → `live`), merging chronologically by `id` with no duplicates.

### External Real-Match Feed (`GET /api/external/matches`)
- Fetches exclusively from CricketData.org (`v1/currentMatches` + `v1/matches`), merging by match ID (keeping fresher `score[]`/`status` from `currentMatches` and filling missing `venue`/`teams`/`dateTimeGMT` from `matches`).
- Classifies each match as `LIVE`, `UPCOMING`, or `RESULT` (`matchEnded` → `RESULT`, `matchStarted` → `LIVE`, otherwise `UPCOMING`), formats start times in `Asia/Kolkata` (`IST`), and never invents matches.
- Server-side cache TTL is **40 minutes** (≤ 72 calls/day) with a hard UTC-day cap of **90 calls/day** and automatic sync against CricketData.org's `info.hitsToday` / `info.hitsLimit` (leaving a safety margin below 100/day). The API key is never logged or serialized.
- Existing response fields (`configured`, `updatedAt`, `matches`, and per-match `id`, `name`, `status`, `venue`, `live`, `scores`) remain intact; extended fields add `live`, `upcoming`, `results`, `stale`, `error`, `cacheMinutes`, `state`, `matchType`, `teams`, `startTimeUtc`, and `startTimeIst`.

### Full Scorecard Endpoint (`GET /api/matches/{id}/full-scorecard`)
- Public read-only endpoint (`REPEATABLE_READ`) leaving `GET /api/matches/{id}/scorecard` untouched.
- Reuses `ScorecardCalculator`'s shared per-innings computation (`computeInnings`) for both innings: batting (`R`, `B`, `4s`, `6s`, `SR`, honest stored dismissal label or `not out` / `out` — never inventing catcher/fielder details), `yetToBat` (only when roster is known, i.e., demo match), extras breakdown (`w`, `nb`, `b`, `lb`), total/overs/run rate, bowling (`O`, `M`, `R`, `W`, `Econ`), and fall of wickets (`wicketNumber`, `score`, `over`, `batter`, stored `wicketType`).
- Maidens require a completed 6-legal-ball over by a single bowler with 0 bowler-charged runs (wides and no-balls spoil a maiden; byes, leg-byes, and wickets do not). Before innings 2 begins, `innings2.started` is `false` with empty lists.

---

## Live Deployment & Load Tests (Singapore, `asia-southeast1-eqsg3a`)
- All three Railway services (`krikbuzz-app`, `Postgres` 18 + `postgres-volume`, `Redis` 8.2 + `redis-volume`) run together in **Singapore (`asia-southeast1-eqsg3a`)** (`synchronous_commit = on`). Zero services remain in Amsterdam (`ams`).
- **Verification summary (26 Dec 2026, `0e46955`):**
  - Backend unit + Testcontainers integration tests: **`81/81` passed** (`0` failures, `0` errors, `0` skips).
  - Live contract tests (`scripts/contract-test.mjs`): **`29/29` passed** (`0` failed); throwaway contract test user removed after fresh `pg_dump`.
  - Frontend static export build: `7/7` routes prerendered.
  - Voice Ask & offline scorecard: **Not verified** on a real device.
- Warm HTTP RTT (from India): median **`118 ms`** (down from `276 ms` in `ams`).
- **Post-release 50-client runs (26 Dec 2026, `0e46955`):** 5 consecutive runs (`60 s` each, `5` mid-run reconnects, `113` balls / `5,650` expected deliveries — `5,085` steady + `565` reconnect; HTTP `Date` skew calibrated from India, `±176–253 ms` uncertainty): **`0` missed**, **`0` duplicates**, `9` WS errors (all in Run 1; `0` in Runs 2–5), `0` unexpected closes, and **`0` balls > 1 s** (worst `718 ms`).
  - Run 1 (`130112..130134`, 23 balls): `p50=334 ms`, `p95=469 ms`, `p99=472 ms`, `max=472 ms`, `0` > 1 s (**`9` WS errors**, `0` closes).
  - Run 2 (`130146..130168`, 23 balls): `p50=213 ms`, `p95=317 ms`, `p99=321 ms`, `max=573 ms`, `0` > 1 s (`0` errors, `0` closes).
  - Run 3 (`130172..130193`, 22 balls): `p50=208 ms`, `p95=366 ms`, `p99=709 ms`, `max=718 ms`, `0` > 1 s (`0` errors, `0` closes).
  - Run 4 (`130198..130219`, 22 balls): `p50=215 ms`, `p95=328 ms`, `p99=346 ms`, `max=423 ms`, `0` > 1 s (`0` errors, `0` closes).
  - Run 5 (`130223..130245`, 23 balls): `p50=178 ms`, `p95=367 ms`, `p99=451 ms`, `max=451 ms`, `0` > 1 s (`0` errors, `0` closes).
- **Earlier baseline runs** (`42633..42769`, `112` balls / `5,600` expected deliveries): `0` missed, `0` duplicates, `1` WS error (Run 3), `0` unexpected closes, and **`1` isolated ball over 1 s** (`seq=42636`, `p50=153 ms`, `max=1222 ms` in Run 1).
- Recent Singapore server timings (`n=76`): `dbCommitMs` p50 `21 ms` / p95 `75 ms` / p99 `118 ms` / max `118 ms` (vs `ams` p95 `259 ms` / p99 `709 ms` / max `749 ms`), `redisPublishMs` p50 `4 ms`, `wsFanoutMs` p50 `0 ms`.

---

## Key Design Trade-Offs

| Decision | Chosen Approach | Trade-Off / Why |
|---|---|---|
| Ball creation & prediction locking | `SELECT ... FOR UPDATE` on `matches` row | Eliminates race conditions between ball creation, `/simulate`, and predictions across multiple instances. Slightly serializes writes per match, which is negligible at 1 ball / 2.5 s. |
| Realtime transport | Raw `TextWebSocketHandler` + Redis Pub/Sub (no STOMP/SockJS) | Smaller wire format, simpler replay/dedupe semantics, works identically for browsers and contract-test scripts. Lacks built-in broker durability, compensated by DB gap-fill + 3 s reconciliation. |
| Frontend packaging | Next.js static export served by Spring Boot on same origin | Single deployable Docker image, zero CORS issues in production, simple Railway deploy. No SSR or dynamic un-prerendered path segments (uses `/matches/demo/` + `/match/?id=`). |
| AI grounding | Allowlisted query enum + Java math + hardened `FactVerifier` | Rejects digits, word-numbers, ordinals/milestone plurals (`"4th"`, `"100s"`), wrong-place stat swaps, and disallowed roster names; prompt injection cannot alter computed scores. See `README.md` for documented remaining gaps. |
| AI commentary, summaries & quota | Presence-gated (Redis cross-instance counts) + bounded async queue + RPM/daily caps (`LLM_DAILY_LIMIT=450`, `LLM_RESERVED_DAILY_INTERACTIVE=350`, `LLM_RPM_LIMIT=15`, `LLM_RESERVED_INTERACTIVE=10`, midnight `America/Los_Angeles` reset in Redis, fail-open local fallback) + shared 429 cooldown + template fallback | Zero wasted quota with no viewers (commentary and innings summaries), counter survives restarts across instances, and zero ball delay on Redis/LLM failures. |
| Moderation timeout | Default `4000 ms` (`MODERATION_TIMEOUT_MS`), zero DB tx during LLM call | Keeps chat reliable without holding DB connections during external HTTP calls. If Gemini times out or quota is exhausted, fallback fails open to the EN/HI/Hinglish local blocklist (explicit profanity + clear self-harm/harassment phrases), so subtle abuse can still get through. |
| Database durability | PostgreSQL `synchronous_commit = on` | Prevents losing committed balls on DB crash so WS replay stays authoritative. On Railway Singapore shared storage: `dbCommitMs` p50 `21 ms`, p95 `75 ms`, p99 `118 ms` (improved from `ams` p99 `709 ms`). |
| Scheduling | Dedicated `spring.task.scheduling.pool.size = 4` | Prevents 3 s WS reconciliation and 15 s prediction recovery sweeps from blocking the 2.5 s simulator tick. |
| Engine state reconstruction | Pure Java `reconstructState` from current run's `balls` | Guarantees exact consistency across restarts and leader failover with zero state drift. Reads up to ~250 rows per tick in T20; acceptable now, would move to persisted snapshots at 100k-fan scale. |
