# Krikbuzz Live

Real-time cricket match centre with AI commentary, verified match Q&A, over predictions, live leaderboard, and moderated fan chat.

- **Live Deployment (Railway):** https://krikbuzz-app-production.up.railway.app
- **Match Centre:** https://krikbuzz-app-production.up.railway.app/matches/demo

---

## Architecture

One Docker image serves the Next.js static export frontend, REST API (`/api/**`), and raw WebSocket stream (`/ws`) from the same origin.

```mermaid
flowchart LR
    Browser["Browser / Mobile (Next.js JS-only)"] -->|HTTP /api + Static UI| LB["Nginx LB (Compose) / Railway Edge"]
    Browser <-->|"WS /ws?matchId=demo&since=lastSeq"| LB
    LB --> App1["Spring Boot Instance 1 (Java 21)"]
    LB --> App2["Spring Boot Instance 2 (Java 21)"]
    App1 <-->|"SELECT FOR UPDATE / JPA / Flyway"| PG[("PostgreSQL")]
    App2 <-->|"SELECT FOR UPDATE / JPA / Flyway"| PG
    App1 <-->|"Leader Lock, Presence, Rate Limit, Pub/Sub"| Redis[("Redis")]
    App2 <-->|"Leader Lock, Presence, Rate Limit, Pub/Sub"| Redis
    App1 -.->|"Moderation, Ask, Commentary, Summary"| LLM["Gemini / Groq API"]
```

### Backend Packages (`backend/src/main/java/com/krikbuzz/live`)
- `auth` — JWT (`HS256`, JJWT `0.13.0`), BCrypt, role enforcement (`FAN` / `ADMIN`), concurrent-safe admin seeding.
- `match` — Matches, balls API, `REPEATABLE_READ` scorecard snapshot (`lastSeq`), 20-run retention pruning.
- `simulator` — Pure Java `CricketEngine` (extras, strike rotation, wickets, 1/5 overs cap per bowler, never consecutive overs), Redis leader lock with atomic Lua renew/release, `FOR UPDATE` serialized ball creation.
- `realtime` — Raw `TextWebSocketHandler` at `/ws`, `ConcurrentWebSocketSessionDecorator` with FIFO non-blocking virtual-thread outbound queues, buffered DB replay, gap recovery, periodic DB reconciliation, Redis pub/sub fan-out, and cross-instance Redis viewer presence tracking (`MatchPresenceService`).
- `prediction` — Next-over predictions locked on the same `matches` row as ball creation, idempotent over scoring (`scored_overs` PK), crash-recovery sweep, stable tie-broken leaderboard.
- `chat` — Redis Lua sliding-window rate limiter (5 msgs / 10 s / user), AI moderation with EN/HI/Hinglish blocklist fallback (4 s configurable timeout, zero DB transaction held during LLM calls).
- `ai` — `LlmClient` abstraction (`GeminiLlmClient` using `gemini-3.5-flash-lite`, `GroqLlmClient`, `NoopLlmClient`), RPM + UTC daily budget caps reserving capacity for interactive calls, `FactVerifier`, `MatchStatsQueryService`, async `CommentaryService`, `AskMatchService`, and `InningsSummaryService`.
- `common` — `/api/health`, unified `ApiError` handler, and `StaticPageController` forwarding clean Next.js static export routes.

### Frontend (`frontend/`)
- Next.js `16.5.3` static export (`output: "export"`, `trailingSlash: true`), React `19.3.1`, **JavaScript only** (`.js` / `.jsx` with JSDoc shapes in `src/lib/types.js`), Tailwind CSS `4.3.5`.
- React Bits `JS-TW` components installed one at a time via shadcn CLI: `CountUp`, `BlurText`, `SpotlightCard`, `AnimatedList` (no WebGL backgrounds or cursor effects on the match centre; honors `prefers-reduced-motion`; instant `aria-live` score updates).
- All user and AI text is rendered strictly as plain React text nodes (no `dangerouslySetInnerHTML` or `innerHTML`).

---

## Local Setup

### Prerequisites
- Java 21+ (Maven Wrapper included at `backend/mvnw` / `backend/mvnw.cmd`)
- Node.js 22+ (for local frontend dev/build and test scripts)
- Docker Desktop (for Testcontainers integration tests and local Compose stack)

### 1. Configure Environment
Copy `.env.example` to `.env` and fill in your own strong local values (never commit `.env`):
```bash
cp .env.example .env
```

### 2. Run Full Stack via Docker Compose (2 App Instances + Nginx + Postgres + Redis)
```bash
docker compose up -d --build
```
- App through load balancer: `http://localhost:8080`
- Health check: `http://localhost:8080/api/health`

### 3. Local Frontend Dev Server (Optional)
```bash
cd frontend
npm install
npm run dev
```
Set `NEXT_PUBLIC_API_BASE_URL=http://localhost:8080` and `NEXT_PUBLIC_WS_BASE_URL=ws://localhost:8080` if developing the frontend separately from Spring Boot.

---

## Environment Variables

See [`.env.example`](.env.example) for the complete template. No real secrets or passwords belong in code or git.

| Variable | Default | Purpose |
|---|---|---|
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://localhost:5432/krikbuzz` | PostgreSQL JDBC URL |
| `SPRING_DATASOURCE_USERNAME` | `krikbuzz` | PostgreSQL username |
| `SPRING_DATASOURCE_PASSWORD` | *(required)* | PostgreSQL password |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` | `localhost` / `6379` / empty | Redis connection |
| `JWT_SECRET` | *(required, ≥32 bytes)* | Shared HMAC signing key across instances |
| `JWT_EXPIRATION_SECONDS` | `86400` | JWT TTL in seconds |
| `ADMIN_EMAIL` / `ADMIN_PASSWORD` / `ADMIN_NAME` | empty / empty / `Krikbuzz Admin` | Optional startup admin seeding (never promotes existing `FAN`) |
| `ALLOWED_ORIGINS` | `http://localhost:3000,http://localhost:8080` | Allowed CORS & WebSocket `Origin` headers (never `*`) |
| `SIMULATOR_ENABLED` | `true` | Enables demo match leader simulation |
| `DEMO_SIMULATOR_INTERVAL_MS` | `2500` | Ball interval (ms, clamped ≤ 3000) |
| `DEMO_SIMULATOR_LOCK_TTL_MS` | `8000` | Redis leader lock TTL (ms) |
| `DEMO_OVERS_LIMIT` | `20` | Overs per innings for demo match |
| `DEMO_RETAIN_RUNS` | `20` | Number of latest demo runs retained |
| `LLM_PROVIDER` | `none` | `gemini` \| `groq` \| `none` |
| `LLM_MODEL` | `gemini-3.5-flash-lite` | Provider model name |
| `LLM_API_KEY` | empty | Provider API key (set only via env/platform secrets) |
| `LLM_TIMEOUT_MS` | `4000` | Timeout for commentary, Ask, and summaries |
| `MODERATION_TIMEOUT_MS` | `4000` | Timeout for chat moderation |
| `LLM_RPM_LIMIT` | `30` | Sliding 60 s total call cap |
| `LLM_RESERVED_INTERACTIVE` | `10` | Per-minute calls reserved for moderation & Ask |
| `LLM_DAILY_LIMIT` | `1000` | UTC daily total call cap (`0` = unlimited) |
| `LLM_RESERVED_DAILY_INTERACTIVE` | `200` | Daily calls reserved for moderation & Ask |
| `AI_ASYNC_ENABLED` | `true` | Enables background commentary & summary workers |
| `ASK_RATE_LIMIT_MAX` / `ASK_RATE_LIMIT_WINDOW_MS` | `5` / `60000` | Per-user Ask sliding-window limit |
| `NEXT_PUBLIC_API_BASE_URL` / `NEXT_PUBLIC_WS_BASE_URL` | empty | Leave empty for same-origin builds |

---

## Admin Seeding
At startup, `AdminSeeder` checks `ADMIN_EMAIL` and `ADMIN_PASSWORD`:
- If both are set and no user exists with that normalized email, it inserts one `ADMIN` account (concurrent-safe across two instances via unique constraint handling).
- If that email already exists as a `FAN`, **it is never promoted**; an error is logged instead.
- If either variable is unset, seeding is skipped cleanly.

---

## Deployment (Single Docker Image & Railway)
The root [`Dockerfile`](Dockerfile) performs a 3-stage build:
1. `node:22-alpine` builds `frontend/` static export into `/frontend/out`.
2. `maven:3.9-eclipse-temurin-21` builds the Spring Boot JAR.
3. `eclipse-temurin:21-jre` serves the JAR plus `/app/static` on port `8080` as a non-root user with `/api/health` healthcheck.

On **Railway** (`railway.json` sets `sleepApplication: false` so WebSockets and the simulator never sleep):
- Services: `krikbuzz-app` (1 replica), managed `Postgres` (private), managed `Redis` (private).
- Deploy: `railway up --service krikbuzz-app --detach --json`
- Always set `JWT_SECRET`, `ADMIN_EMAIL`, `ADMIN_PASSWORD`, `LLM_API_KEY`, and `ALLOWED_ORIGINS` as platform variables — never in git.

---

## AI Commentary Behavior (Honest Quota Note)
- **Live AI commentary runs only while at least one WebSocket viewer is connected to that match** (tracked across all app instances via Redis TTL keys in `MatchPresenceService` with 30 s TTL and 10 s heartbeat). When zero viewers are watching, commentary immediately uses crisp template lines with zero LLM calls.
- When the RPM cap, UTC daily cap (`LLM_DAILY_LIMIT` minus `LLM_RESERVED_DAILY_INTERACTIVE`), or provider quota (`HTTP 429 RESOURCE_EXHAUSTED`) is reached, commentary falls back automatically to templates (with a 60 s per-minute / 300 s daily cooldown) so balls are never delayed and interactive capacity stays reserved for moderation and Ask.
- On the Gemini Free Tier (`500` requests/day observed on `gemini-3.5-flash-lite`), set `LLM_DAILY_LIMIT=500` and `LLM_RESERVED_DAILY_INTERACTIVE=100` until billing is enabled.

---

## Test Commands

### Backend Unit & Integration Tests (Testcontainers: real Postgres + Redis)
```bash
cd backend
./mvnw -B test          # macOS/Linux
.\mvnw.cmd -B test      # Windows
```

### Frontend Static Export Build
```bash
cd frontend
npm run build
```

### Live Contract Test Suite
```bash
node scripts/contract-test.mjs https://krikbuzz-app-production.up.railway.app
```
*(Optional: set `ADMIN_EMAIL` and `ADMIN_PASSWORD` in your shell to also exercise `POST /api/matches/demo/simulate` as `ADMIN`.)*

### 50-Client WebSocket Load Test (with Mid-Run Reconnect Check)
```bash
CLIENTS=50 DURATION_SEC=60 RECONNECT_COUNT=5 node scripts/load-test.mjs https://krikbuzz-app-production.up.railway.app
```

---

## Architecture Answers

### 1. How does a reconnecting fan get missed balls?
1. On initial load, the client calls `GET /api/matches/{id}/scorecard`, which computes totals and `lastSeq` inside a single `REPEATABLE_READ` snapshot.
2. It connects `WS /ws?matchId=<id>&since=<lastSeq>`. On any disconnect, the client reconnects with exponential backoff + jitter and sends its highest seen `seq` as `since`.
3. On the server (`RealtimeHub` + `ClientSession`), the session is **registered first** in replay mode so incoming live balls are buffered in a bounded deque (`1000` events).
4. The server streams stored balls with `seq > since` in ascending order using paced batches (`200` balls/batch), then flushes the live buffer while skipping any `seq <= lastSentBallSeq`. If the live buffer overflowed during a huge replay, it loops another DB catch-up pass.
5. On the Redis pub/sub path, any `seq` gap triggers an immediate DB range backfill, and a 3 s scheduled reconciliation catches lost Redis messages even if no newer ball arrives. Pruned balls are skipped permanently rather than stalling.
6. The client also ignores any duplicate or older `seq <= lastSeq`.

### 2. How are invented stats prevented?
- **Ask the Match:** The LLM is only allowed to classify the question (wrapped inside `<question>` data tags) into an allowlisted `QueryType` enum (`TOP_SCORER`, `BATTER_RUNS`, `BOWLER_FIGURES`, `SCORE`, `RUN_RATE`, `WICKETS`, `EXTRAS`, `FOURS`, `SIXES`, `LAST_OVER`, `TARGET`, or `UNSUPPORTED`). Java computes every number strictly from stored balls of the current `runId`. Prompt injections and out-of-scope questions return HTTP `200` with a clear refusal.
- **Fact verification:** Before any LLM-worded commentary, Ask reply, or innings summary highlight is returned or broadcast, `FactVerifier` parses every numeric token and checks it against the exact allowed computed numbers, forbids mentioning any roster player outside the allowed set (full name or surname), and requires key entities (such as the batter/top scorer) to appear. Any mismatch falls back immediately to a deterministic template.
- **Chat safety:** User and AI text is always rendered as plain React text nodes — never as HTML.

### 3. What breaks first at 100,000 fans?
In roughly the order bottlenecks hit:
1. **Single-instance WebSocket memory, file descriptors, and outbound fan-out CPU** — 100k concurrent TLS/WS sockets and JSON serialization per ball exceed a single JVM/LB node. *Fix:* horizontal shard/edge gateway tier (e.g., 10–20 stateless WS fan-out nodes behind L4/L7 LB with OS `ulimit` and epoll tuning) + serialize each ball JSON **once** per event before fanning out.
2. **Redis Pub/Sub single-thread fan-out & network egress** — publishing to many subscriber nodes plus presence heartbeats saturates one Redis node. *Fix:* Redis Cluster / sharded pub-sub or Kafka/NATS JetStream for broadcast fan-out, and batch presence updates.
3. **Database hot row & `reconstructState` read amplification** — `SELECT ... FOR UPDATE` on `matches` serializes writes per match, and reloading all balls of the current run every 2.5 s plus heavy 15 s prediction-recovery `GROUP BY` queries contend on Postgres I/O. *Fix:* persist compact engine state on `match_runs` (no full-history reload per tick), index partial unscored overs, and move read-heavy scorecard/leaderboard endpoints to Redis cache + read replicas.
4. **PostgreSQL WAL commit latency** — Railway shared-storage WAL fsync already showed 130–608 ms tail spikes during normal load. *Fix:* dedicated provisioned IOPS Postgres with connection pooling (PgBouncer) and keeping HTTP/LLM calls strictly outside DB transactions.
5. **LLM quota & synchronous chat/Ask bursts** — moderation and Ask HTTP calls hit provider RPM/RPD caps and add 0.3–3.7 s tail latency. *Fix:* paid tier quota, local fast classifier tier before LLM moderation, cached answers for common Ask queries, and stricter per-user/global rate limits.

---

## Known Limitations
- **Real browser UI verification:** Chrome remote debugging (`DevToolsActivePort`) was unavailable in the test environment, so the Phase 8 live UI at 360 px and desktop was verified via HTTP/API/WS smoke tests rather than in an interactive Chrome window.
- **Clock sync on Windows host:** The local `w32time` service was stopped, so load tests calibrate local-vs-server offset using HTTP `Date` second-boundary probes (~±300 ms uncertainty). Run `scripts/load-test.mjs` on an NTP-synced host in the same region for strict sub-second SLA certification.
- **Railway single-instance Postgres WAL spikes:** `dbCommitMs` reached 130–608 ms on ~11% of balls on shared storage (`synchronous_commit` intentionally kept `on` for durability).
- **Single app replica on Railway:** Production runs 1 replica on Railway; multi-instance leader failover and Redis fan-out are exercised in Docker Compose (`app1` + `app2` + `nginx`) and Testcontainers integration tests.
- **Historical git secret note:** Commit `aedc322` briefly contained a non-empty `LLM_API_KEY` in `.env.example`, removed in `09d57f0`. Rotate that key in Google AI Studio if still active.
- **Railway test account cleanup:** Because Railway Postgres has no public TCP proxy, remove smoke-test users in the Railway Postgres Query tab:
  ```sql
  DELETE FROM users
  WHERE email LIKE 'smoke-%'
     OR email LIKE 'p5-%'
     OR email LIKE 'p6-%'
     OR email LIKE 'p7-%'
     OR email LIKE 'p8-%'
     OR email LIKE 'modlive%'
     OR email LIKE 'mod20-%'
     OR email LIKE 'contract-%';
  ```
