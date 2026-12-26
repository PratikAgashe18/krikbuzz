# Krikbuzz Live

Real-time cricket match centre with AI commentary, verified match Q&A, over predictions, live leaderboard, and moderated fan chat.

- **Live Deployment (Railway):** https://krikbuzz-app-production.up.railway.app
- **Match Centre:** https://krikbuzz-app-production.up.railway.app/matches/demo
- **Architecture & Data Model:** [ARCHITECTURE.md](ARCHITECTURE.md)

---

## Test Login (Throwaway `FAN` Account Only)

Use this throwaway `FAN` account to explore predictions, chat, and Ask the Match on the live demo (never use or publish admin credentials):

| Role | Email | Password |
|---|---|---|
| `FAN` (throwaway demo account) | `demo.fan@krikbuzz.example` | `DemoFan!2026` |

You can also register your own account anytime at `/signup`. Admin seeding is configured strictly via `ADMIN_EMAIL` / `ADMIN_PASSWORD` environment variables.

---

## Bonus: voice Ask and offline scorecard

The mic button in Ask the Match uses the browser speech API and is hidden where unsupported. After one online visit, the demo scorecard opens offline with the last saved score (`sw.js`). **Status:** Not verified on a real device.

## Bonus: real match scores

`GET /api/external/matches` extends the CricketData.org integration (`v1/currentMatches` + `v1/matches`) to power the redesigned home page score strip and **Live / Upcoming / Results** tabs. Set `CRICKET_API_KEY` on the server (never exposed to the client or logs). Responses are cached server-side for **40 minutes** (at most 72 calls/day) with a hard **90 calls/day** UTC safety cap and `info.hitsToday`/`info.hitsLimit` tracking so total use stays under the free plan's 100 calls/day limit. Existing fields (`configured`, `updatedAt`, `matches`, and match `id`, `name`, `status`, `venue`, `live`, `scores`) are kept alongside `live`, `upcoming`, `results`, `stale`, `error`, `cacheMinutes`, `state`, `matchType`, `teams`, `startTimeUtc`, and `startTimeIst` (IST / `Asia/Kolkata`). No matches are invented: unconfigured, empty, or error states display honestly, and the simulated demo match and leaderboard continue working even if the external API fails.

## Feature Status

| Feature | Status | Notes |
|---|---|---|
| Health, matches, balls, scorecard (`lastSeq`), summaries | **Done** | Contract-tested live (`29/29` passed, `0` failed); `REPEATABLE_READ` scorecard snapshot; `81/81` backend tests |
| Signup / login, JWT, BCrypt, RBAC (`FAN` / `ADMIN`) | **Done** | Email normalized, `401`/`403` enforced, admin never promotes `FAN` |
| Live cricket simulator (`demo` always live, 1/5 bowler cap) | **Done** | 500 T20 + 100 5-over tests pass; 20-run retention; monotonic `seq` |
| WebSocket fan-out, replay (`since`), gap & reconciliation recovery | **Done** | Redis pub/sub, slow-client drop, two-instance Compose verified |
| Over predictions (`FOR UPDATE` lock), idempotent scoring, leaderboard | **Done** | Concurrent race/idempotency tests pass; no emails exposed |
| Live chat (5/10 s Redis rate limit) & moderation (`4000 ms` timeout) | **Done** | EN/HI/Hinglish blocklist fallback; no DB tx during LLM call; subtle abuse can still slip through if Gemini times out or quota is exhausted |
| AI Ask the Match (`QueryType` allowlist + `FactVerifier`) | **Done** | Fixed templates for `FOURS`/`SIXES` (`1st`/`2nd` innings), `LAST_OVER` (completed vs in-progress, `team runs`), and innings-1 `TARGET`; Hinglish fallback keywords added; `AskBugFixesTest` + live retest verified (`81/81` backend tests) |
| AI commentary & summaries (presence-gated, Pacific daily cap) | **Done** | Both presence-gated; `450` daily / `350` reserved for Ask+mod (`15`/`10` RPM); midnight `America/Los_Angeles` Redis counter w/ fail-open fallback; live sample `5/5` commentary accepted |
| Chat & commentary history restore (on load & WS reconnect) | **Partial** | `GET /chat` & `GET /commentary` live, tested (`70/70`, no emails/blocked); reconnect reload built; **browser refresh not verified** |
| Next.js JS-only frontend (`CountUp`, `BlurText`, `SpotlightCard`, `AnimatedList`) | **Done** | Static export served by Spring Boot on same origin; 0 HTML sinks |
| 50-client load test — 0 missed, 0 duplicates, reconnect check | **Done** | Post-release Singapore 5-run suite: `totalMissed=0`, `reconnectMissed=0`, `duplicates=0` (5,650 deliveries, 113 balls) |
| 50-client load test — **every delivery < 1 s** | **Done** *(HTTP `Date`-calibrated)* | Post-release Singapore: `5/5` runs had `0` balls > 1 s (`p99` `321–709 ms`, worst `718 ms`); measured from India with HTTP `Date` skew calibration (`±176–253 ms` uncertainty) |
| Interactive Chrome check at 360 px & desktop, voice Ask, offline reload | **Not verified** | Chrome DevTools `DevToolsActivePort` unavailable; voice Ask & offline reload not yet tested on a real device |

---

## Local Setup

### Prerequisites
- Java 21+ (Maven Wrapper included at `backend/mvnw` / `backend/mvnw.cmd`)
- Node.js 22+
- Docker Desktop (for Testcontainers integration tests and local Compose stack)

### 1. Configure Environment
```bash
cp .env.example .env
```
Fill in your own strong local values in `.env` (never commit `.env`).

### 2. Run Full Stack via Docker Compose (2 App Instances + Nginx + Postgres + Redis)
```bash
docker compose up -d --build
```
- Load-balanced app: `http://localhost:8080`
- Health check: `http://localhost:8080/api/health`

### 3. Local Frontend Dev Server (Optional)
```bash
cd frontend
npm install
npm run dev
```
Set `NEXT_PUBLIC_API_BASE_URL=http://localhost:8080` and `NEXT_PUBLIC_WS_BASE_URL=ws://localhost:8080` when running the frontend separately.

---

## Environment Variables

See [`.env.example`](.env.example) for the complete template. Never commit real secrets or passwords.

| Variable | Default | Purpose |
|---|---|---|
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://localhost:5432/krikbuzz` | PostgreSQL JDBC URL |
| `SPRING_DATASOURCE_USERNAME` | `krikbuzz` | PostgreSQL username |
| `SPRING_DATASOURCE_PASSWORD` | *(required)* | PostgreSQL password |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` | `localhost` / `6379` / empty | Redis connection |
| `JWT_SECRET` | *(required, ≥32 bytes)* | Shared HMAC signing key across instances |
| `JWT_EXPIRATION_SECONDS` | `86400` | JWT TTL in seconds |
| `ADMIN_EMAIL` / `ADMIN_PASSWORD` / `ADMIN_NAME` | empty / empty / `Krikbuzz Admin` | Optional concurrent-safe admin seeding (never promotes existing `FAN`) |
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
| `MODERATION_TIMEOUT_MS` | `4000` | Timeout for chat moderation (falls back to blocklist) |
| `LLM_RPM_LIMIT` | `15` | Sliding 60 s total call cap |
| `LLM_RESERVED_INTERACTIVE` | `10` | Per-minute calls reserved for moderation & Ask |
| `LLM_DAILY_LIMIT` | `450` | Daily total call cap (midnight `America/Los_Angeles`, Redis-backed w/ local fallback; `0` = unlimited) |
| `LLM_RESERVED_DAILY_INTERACTIVE` | `350` | Daily calls reserved for moderation & Ask |
| `AI_ASYNC_ENABLED` | `true` | Enables background commentary & summary workers |
| `ASK_RATE_LIMIT_MAX` / `ASK_RATE_LIMIT_WINDOW_MS` | `5` / `60000` | Per-user Ask sliding-window limit |
| `NEXT_PUBLIC_API_BASE_URL` / `NEXT_PUBLIC_WS_BASE_URL` | empty | Leave empty for same-origin builds |

---

## Deployment
The root [`Dockerfile`](Dockerfile) builds everything into one image:
1. `node:22-alpine` builds `frontend/` static export into `/frontend/out`.
2. `maven:3.9-eclipse-temurin-21` packages the Spring Boot JAR.
3. `eclipse-temurin:21-jre` serves the JAR + `/app/static` on port `8080` as a non-root user.

Railway runs all three services together in **Singapore (`asia-southeast1-eqsg3a`)** — `krikbuzz-app` (`sleepApplication: false` in `railway.json`), private managed PostgreSQL 18 (`postgres-volume`, `synchronous_commit = on`), and private managed Redis 8.2 (`redis-volume`). All three were moved sequentially from Amsterdam (`ams`) with zero services remaining in `ams`, keeping the same live URL after a verified local `pg_dump` + Postgres 18 restore test (`0` errors, all 11 tables matched):
```bash
railway up --service krikbuzz-app --detach
```

---

## AI Commentary, Summaries & Quota Behavior
- Both **live AI commentary** and **AI innings summaries** run **only while at least one WebSocket viewer is connected** to that match across all app instances (`MatchPresenceService` via Redis TTL keys). Otherwise deterministic templates are stored and broadcast with zero LLM calls.
- Daily quota resets at **midnight `America/Los_Angeles`** (Google's Gemini quota day) using an atomic Redis Lua script (`krikbuzz:llm:daily:YYYY-MM-DD`, TTL `48h`). If Redis is unavailable, `LlmBudgetManager` fails open to local in-memory state so the live feed never stops.
- Active defaults (matched to Free Tier `500` RPD): `LLM_DAILY_LIMIT=450`, `LLM_RESERVED_DAILY_INTERACTIVE=350` (reserving `350`/day for chat moderation & Ask, capping background commentary + summaries at `100`/day), `LLM_RPM_LIMIT=15`, `LLM_RESERVED_INTERACTIVE=10`.
- On `HTTP 429 RESOURCE_EXHAUSTED`, a shared cooldown (`60 s` per-minute / `300 s` per-day, synced via Redis) pauses **both** `CommentaryService` and `InningsSummaryService`.
- **Chat moderation** defaults to `MODERATION_TIMEOUT_MS=4000` (no DB transaction held during the HTTP call); explicit profanity and clear multi-word self-harm/harassment phrases (EN/HI/Hinglish) are caught immediately by the local blocklist. If Gemini times out or quota is exhausted, moderation fails open to the local blocklist, so **subtle abuse not in the blocklist can still get through**.
- **Live `FactVerifier` sample (post-quota-reset):** `5/5` live commentary lines accepted (`0` rejected, `857–2963 ms`, including `"eighteenth over"` and `"1 single"`); `1/2` Ask phrasings accepted (`TOP_SCORER`: `"Aarav Sharma is the top scorer with 73 runs from 56 balls."`), while `SCORE` from `contract-test.mjs` failed phrasing verification and returned the exact template (logs do not record the rejected raw phrasing text, so true catch vs false positive is unverified).

---

## Live 50-Client Load Test Results (Singapore, `asia-southeast1-eqsg3a`)

Latest post-release runs (`0e46955`, 26 Dec 2026), measured from India (`IST`, skew calibrated via HTTP `Date` second-boundary median, `±176–253 ms` uncertainty). Command: `CLIENTS=50 DURATION_SEC=60 RECONNECT_COUNT=5 node scripts/load-test.mjs https://krikbuzz-app-production.up.railway.app`.

| Run | Seq range (balls) | Skew (±uncertainty) | Missed (steady/reconn) | Duplicates | Errors / Closes | p50 | p95 | p99 | max | Balls > 1 s |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | `130112..130134` (23) | `-252 ms` (±253 ms) | `0` (`0`/`0`) | `0` | `9` / `0` | `334 ms` | `469 ms` | `472 ms` | `472 ms` | `0` |
| 2 | `130146..130168` (23) | `-116 ms` (±211 ms) | `0` (`0`/`0`) | `0` | `0` / `0` | `213 ms` | `317 ms` | `321 ms` | `573 ms` | `0` |
| 3 | `130172..130193` (22) | `-117 ms` (±188 ms) | `0` (`0`/`0`) | `0` | `0` / `0` | `208 ms` | `366 ms` | `709 ms` | `718 ms` | `0` |
| 4 | `130198..130219` (22) | `-123 ms` (±196 ms) | `0` (`0`/`0`) | `0` | `0` / `0` | `215 ms` | `328 ms` | `346 ms` | `423 ms` | `0` |
| 5 | `130223..130245` (23) | `-83 ms` (±176 ms) | `0` (`0`/`0`) | `0` | `0` / `0` | `178 ms` | `367 ms` | `451 ms` | `451 ms` | `0` |

Totals across 5 runs (113 balls, 5,650 expected deliveries — 5,085 steady + 565 reconnect across 25 mid-run reconnects): **`0` missed**, **`0` duplicates**, `9` WS errors (all in Run 1; `0` in Runs 2–5), `0` unexpected closes, and **`0` balls over 1 s** (worst adjusted delay `718 ms`).

*(Previous baseline across 5 runs, `42633..42769`, 112 balls / 5,600 deliveries: `0` missed, `0` duplicates, `1` WS error, `0` closes, `1` isolated client ball > 1 s at `1222 ms`; server stage timings `dbCommitMs` p50 `21 ms` / p95 `75 ms` / p99 `118 ms`, `redisPublishMs` p50 `4 ms`, `wsFanoutMs` p50 `0 ms`.)*

---

## Test Commands

```bash
# Backend unit + Testcontainers integration tests (requires Docker Desktop)
cd backend && ./mvnw -B test        # Windows: .\mvnw.cmd -B test

# Frontend static export build
cd frontend && npm run build

# End-to-end live contract tests
node scripts/contract-test.mjs https://krikbuzz-app-production.up.railway.app

# 50-client WebSocket load test with mid-run reconnect check
CLIENTS=50 DURATION_SEC=60 RECONNECT_COUNT=5 node scripts/load-test.mjs https://krikbuzz-app-production.up.railway.app
```

---

## Answers to Design Questions
Full diagrams, Flyway schema, and trade-offs live in [ARCHITECTURE.md](ARCHITECTURE.md). Short answers:

1. **How does a reconnecting fan get missed balls?**
   First load fetches `GET /api/matches/{id}/scorecard` (`lastSeq` in a `REPEATABLE_READ` snapshot) and opens `WS /ws?matchId=<id>&since=<lastSeq>`. The server registers the session first in replay mode, buffers incoming live balls, streams stored balls with `seq > since` in paced 200-ball batches, then flushes the live buffer without duplicates. Clients reconnect with exponential backoff + jitter sending their last `seq` and ignore `seq <= lastSeq`. Redis gap-fill and a 3 s DB reconciliation sweep recover lost pub/sub messages.
2. **How are invented stats prevented?**
   For Ask, the LLM only maps the question (inside `<question>` tags) to an allowlisted `QueryType` enum; Java computes every number strictly from the current `runId`'s stored balls. Before any LLM-worded commentary, Ask answer, or summary highlight is sent, `FactVerifier` checks every numeric token and roster player name/surname against the computed facts; mismatches fall back immediately to deterministic templates.
3. **What breaks first at 100,000 fans?**
   (1) Single-instance WS memory, file descriptors, and per-ball fan-out CPU → shard WS gateway nodes and serialize ball JSON once. (2) Single Redis pub/sub node egress → sharded pub-sub / Kafka / NATS JetStream. (3) `matches` `FOR UPDATE` contention and full-run `reconstructState` reads → persist engine state snapshots, cache scorecards/leaderboards in Redis, add read replicas. (4) Postgres WAL commit spikes → provisioned IOPS + PgBouncer. (5) LLM RPM/RPD caps and moderation latency → paid quota, local fast classifier tier, cached common Ask answers.

---

## Additional Read Endpoints (UI Refresh Restore)

Existing contract response fields (including `GET /api/matches/{id}/balls`, `scorecard`, and `POST /chat`) are unchanged. Two public read-only endpoints restore history on page reload:

- `GET /api/matches/{id}/chat?limit=50` — returns `{"messages": [...]}` (oldest to newest, `limit` `1..100`, `400` invalid, `404` unknown match). Never returns emails or blocked (`422`) messages (blocked messages are not persisted). Also reloaded automatically after a WebSocket reconnect (`reconnecting` → `live`), merging by message `id` without duplicates.
- `GET /api/matches/{id}/commentary?since=<seq>&limit=60` — returns `{"commentary": [{"seq", "text"}]}` (ascending `seq`, `commentary IS NOT NULL`, `since >= 0`, `limit` `1..200`, `400` invalid, `404` unknown match).
- `GET /api/matches/{id}/full-scorecard` — public read-only endpoint (`REPEATABLE_READ`) powering the **Scorecard** tab (desktop and mobile). Reuses `ScorecardCalculator` for both innings (batting `R`/`B`/`4s`/`6s`/`SR` + honest stored dismissal label or `not out`/`out`, `yetToBat` when roster is known, extras breakdown, total/overs/run rate, bowling `O`/`M`/`R`/`W`/`Econ`, fall of wickets, and empty state before innings 2 starts). Keeps `GET /api/matches/{id}/scorecard` unchanged.

---

## AI Usage Log

| Tool | What It Generated | What Was Checked / Changed |
|---|---|---|
| Antigravity AI coding assistant (Gemini) | Fixed the 4 Ask bugs (`MatchStatsQueryService.java`: `useTemplateOnly` fixed templates for `FOURS`/`SIXES` using `ordinalInnings`, innings-1 `TARGET`, and `LAST_OVER` distinguishing completed vs in-progress with `team runs` + `legalBalls` in facts/allowedNumbers; `AskMatchService.java`: skip LLM phrasing when `useTemplateOnly` and added missing Hinglish fallback keywords), added `AskBugFixesTest.java` (4 tests), updated `AiUnitTest.java` `LAST_OVER` assertion, synced `README.md` & `ARCHITECTURE.md` | Full backend suite passed `81/81` (`0` failures, `0` errors, `0` skips); frontend built `7/7` routes; committed & deployed `0e46955` (`09da3457-2bfa-443f-8127-fcaaafe7ee84`); retested the 4 Ask questions live against run #535 balls (all exact; `TARGET` was checked in innings 2 while innings-1 `target == null` is unit-tested); ran contract tests (`29/29`, `0` failed) and 5×50-client load tests (`0` missed, `0` duplicates, `9` WS errors in Run 1, `0` balls > 1 s; earlier baseline had `1` ball > 1 s). Took fresh `pg_dump` outside Git (`krikbuzz-prod-2026-12-26.dump`, 571,459 bytes) and deleted only `contract-1798267059446@example.com` + its rows (`1` prediction, `1` prediction_score, `1` user_score, `4` chat_messages); 4 original users remain and temporary TCP proxy is closed. |
| Antigravity AI coding assistant (Gemini) | UI cleanup (`AppHeader.jsx` removed `"Demo Match"`/`"Home"` nav link, `RealMatches.jsx` renamed to `"Match Schedule"` removing `"World Cricket"` and source/cache line, `page.js`/`ScoreStrip.jsx`/`ScoreboardPanel.jsx` removed `"Simulated match"` labels and `"Demo run #"`, `AuthForm.jsx` signup badge replaced with Krikbuzz logo and description removed), `ExternalMatchService.java` stale/unstarted match fix + `excludesStaleOrUnstartedMatchesFromLive` test, `AskMatchPanel.jsx` voice fills question box without auto-submitting, and docs update | Tested 11 live Ask the Match queries (Hinglish & English, minimal AI calls) against `/api/matches/demo/full-scorecard` and found 3 live phrasing/meaning bugs (`TARGET` in innings 1 answered `"Jeetne ke liye 28 run chahiye."`, `FOURS`/`SIXES` phrased `"innings": 2` as `"across 2 innings"`/`"in the 2 innings"`) plus `LAST_OVER` partial-over ambiguity and Hinglish gaps in `fallbackPlan()`. Did **not** modify answer logic yet per user instruction. |
| Antigravity AI coding assistant (Gemini) | Added `TeamBadge.jsx` and `teamLogoSrc()` to display user-supplied Mumbai Mavericks (`frontend/public/mumbai-mavericks.png`, `1536×1024` RGBA PNG) and Bengaluru Blazers (`frontend/public/bengaluru-blazers.jpg`, black-background JPG) logos on the home hero card, top score strip, live scoreboard header, and full scorecard innings headers (falling back to monogram badges for other teams) | Logo provenance: both team logo images were supplied by the user as chat uploads (original creation tool not specified). Built frontend and visually verified both themes at `360 px` and desktop. |
| Antigravity AI coding assistant (Gemini) | Frontend cleanup: replaced header icon/text with `frontend/public/krikbuzz-logo.png` (`alt="Krikbuzz"`, `36 px` desktop / `28 px` at `360 px`), removed hero description & feature list, leaderboard explanation, footer text, and login `"Welcome back"` badge/description; kept single `"Simulated match"` label on main card and score strip; replaced visitor-facing `CRICKET_API_KEY`/setup copy with `"Live scores are unavailable right now"` (keeping CricketData.org source line only when data is shown) | Logo provenance: `krikbuzz-logo.png` was supplied by the user as an uploaded chat attachment (`2000x666` RGBA PNG; original creation tool not specified) and copied to `frontend/public/krikbuzz-logo.png` (it was not found in the project root). Verified form labels, error messages, and accessibility text preserved; built frontend (`7/7` routes) and checked Light/Dark screenshots at `360 px` and desktop. Waiting for user OK before committing/deploying. |
| Antigravity AI coding assistant (Gemini) | Light/dark theme CSS variable restyle (`globals.css`, `theme.js`, `ThemeToggle.jsx`, zero-flash `<head>` init script in `layout.js`, PWA `manifest.webmanifest` + `sw.js` `krikbuzz-v2`), full-app color token migration across all pages/components | Verified zero hard-coded colors left in `frontend/src/`; checked Light/Dark contrast (≥ 5.8:1 muted, ≥ 16:1 body), `360 px` zero overflow across all pages/tabs, system preference default, reload persistence, and live deployment (`e040ad0`). |
| Antigravity AI coding assistant (Gemini) | Full scorecard (`GET /api/matches/{id}/full-scorecard`, shared `ScorecardCalculator.computeInnings`, `FullScorecardPanel.jsx`, desktop & mobile `Scorecard` tabs with live refresh and keyboard navigation), cricket-rule maidens/extras/fall-of-wickets/honest dismissals, `ScorecardCalculatorTest` (+2 tests incl. full 20-over invariant check) and `MatchSimulatorIntegrationTest` assertion, `EventFlashBanner.jsx` fix (replaced `BlurText` blur/opacity-0 entrance with instant high-contrast `FOUR`/`SIX`/`WICKET` banner), `README.md` and `ARCHITECTURE.md` updates | Verified existing `/scorecard` endpoint and DTOs untouched; confirmed live `EventFlashBanner` previously started at `opacity: 0; filter: blur(6px)`; built frontend (`7/7` routes) and verified `360 px` mobile + `1280 px` desktop scorecard screenshots (`scrollWidth=360`, zero overflow); ran full backend test suite with Docker (`76/76` passed, `0` failures, `0` errors, `0` skipped). |
| Antigravity AI coding assistant (Gemini) | Home page redesign (original `BrandMark` SVG emblem, top scrolling `ScoreStrip`, featured `SIMULATED MATCH` hero card, keyboard-accessible `Live`/`Upcoming`/`Results` `RealMatches` tabs in IST, `HomeLeaderboardCard` two-column desktop / single-column mobile layout), extended `ExternalMatchService` (`v1/currentMatches` + `v1/matches`, 40-min cache, 90/day UTC cap + `hitsToday` guard, IST conversion, stale/error states, no key exposure), `ExternalMatchServiceTest` (6 unit tests), `README.md` and `ARCHITECTURE.md` updates | Verified all existing required endpoints unchanged; checked CricketData.org docs for live/upcoming/finished fields (`dateTimeGMT`, `matchStarted`, `matchEnded`, `venue`, `teams`, `score`); ran full backend suite (`74/74` passed, `0` skipped, Testcontainers Postgres/Redis) and `frontend` production build (`7/7` static routes); captured headless Chrome screenshots at `1280px` (populated & API-error fallback) and `360px` against a local preview server. Live CricketData.org key and interactive browser tab/scroll checks still await user review. |
| Antigravity AI coding assistant (Gemini) | Backend Spring Boot packages (`auth`, `match`, `simulator`, `realtime`, `prediction`, `chat`, `ai`, `common`), Flyway `V1`–`V9` migrations, JUnit 5/Testcontainers tests, Next.js JS-only frontend (`frontend/`), React Bits `JS-TW` wiring, `Dockerfile`, `docker-compose.yml`, `scripts/contract-test.mjs`, `scripts/load-test.mjs`, `README.md`, `ARCHITECTURE.md` | Enforced live verification before passing phases; rejected fallback results as LLM passes; required fixing `Set.of` duplicate-element bug, Spring Boot `LlmProperties` record binding crash, 1/5 bowler overs cap, singular/plural grammar, `AnimatedList` hidden-tab mounting, `loadAuth` event recursion, `MODERATION_TIMEOUT_MS=2000` default, and clearing stale innings summaries on `runId` change. Audited tracked files and Git history (confirmed `aedc322` is unreachable locally, not on `main`). Ran Task 2 Postgres backup/local-restore test, Railway region move (`Postgres`, `Redis`, `krikbuzz-app` → `asia-southeast1-eqsg3a`, `synchronous_commit=on`), 5 Singapore 50-client load tests, Task 3 `FactVerifier` hardening (`66/66`), quota fix (`450`/`350` daily, `15`/`10` RPM, midnight `America/Los_Angeles` Redis counter, shared 429 cooldown, presence-gated summaries), Task 4 public history endpoints (`GET /chat`, `GET /commentary`) + refresh restore (`70/70`, `0` skipped), live `FactVerifier` sample (`5/5` commentary accepted, `1/2` Ask rejected), `backend/mvnw` chmod `+x` (`42d6c2c`), chat reload on WS reconnect, and Task 5 doc sync. |
| Claude (Anthropic) | Code review, login-loop fix suggestion, real-match scores feature (`external/`, `RealMatches.jsx`), voice Ask and offline scorecard, link colour fix | Backend tests (63/63) and frontend build run through Antigravity. Voice Ask and offline reload not yet tested on a real device. |
| Gemini API (`gemini-3.5-flash-lite`) | Live chat moderation verdicts (EN/HI/Hinglish), per-ball commentary (presence-gated), Ask query classification/phrasing, and innings summary wording | Every number and player name checked by Java `FactVerifier`; verified live `20/20` moderation verdicts (`task-712`) and live error logging exposing Free Tier `500` RPD `HTTP 429`. |

---

## Known Limitations
- **Interactive browser & device checks (not verified):** Chrome DevTools `DevToolsActivePort` was unavailable in this environment, so mobile (`360 px`), desktop visual layout, page refresh restore, voice Ask on a real mic, and offline PWA reload were not verified in an interactive browser/device.
- **Clock sync on Windows host:** `w32time` is running (`Stratum 5`, `time.windows.com`), though `Root Dispersion` was still `8.7180049s`; `scripts/load-test.mjs` calibrates skew via HTTP `Date` second-boundary probes (`±138–280 ms` uncertainty from India to Singapore). Run on a converged NTP-synced host for strict sub-second SLA certification.
- **Railway deployment topology:** All 3 services (`krikbuzz-app`, `Postgres`, `Redis`) and both volumes run in **Singapore (`asia-southeast1-eqsg3a`)** (`1` app replica, `synchronous_commit = on`). Multi-instance fan-out and failover are verified in Docker Compose (`app1` + `app2` + `nginx`) and Testcontainers.
- **Moderation fallback limitation (fail-open):** `MODERATION_TIMEOUT_MS=4000` gives Gemini more headroom than the previous `2000 ms` (which missed 2/7 subtle abuse messages on timeout), and the local blocklist catches explicit profanity plus clear multi-word self-harm/harassment phrases. However, because fallback fails open to avoid rejecting innocent fan messages during outages, **novel or subtle abuse can still get through if Gemini times out or the daily quota is exhausted**.
- **Git history note (`aedc322`):** Commit `aedc322` (which held a non-empty `LLM_API_KEY` in `.env.example`) and `09d57f0` (which removed it) are **not** on `main` or any branch — they exist only as unreachable dangling objects in the local `.git` store. On `main`, the corresponding commits are `eed5bfb` and `671b90c`, both with an empty `LLM_API_KEY=`. Rotate that key if it was ever active (and run `git gc --prune=now` locally if desired to remove dangling objects).
- **Unverified Ask phrasing rejection:** During post-deploy `contract-test.mjs`, 1 `SCORE` phrasing failed `FactVerifier` and returned the exact template; logs do not print rejected raw candidate text, so whether it was a true hallucination catch or false positive is unverified.

### `FactVerifier` Limitations
- **Qualitative prose without numbers:** does not verify claims like `"clean bowled"` (when dismissed caught), shot directions (`"over long-on"`), or subjective claims (`"record chase"`).
- **Single-word numeric synonyms:** does not catch `"pair"`/`"brace"`/`"couple"` (`2`), `"single"` (`1`), `"double"` (`2`), `"triple"` (`3`), `"duck"` (`0`), or `"dot"` (`0`).
- **Compounds beyond two words & spelled decimals:** handles two-word compounds (`"twenty-five"`, `"twenty-first"`) and `"one hundred"`, `"half-century"`, `"century"`, `"ton"`, `"dozen"`, `"fifer"`, `"hat-trick"`, but not `"one hundred and fifty-two"`, `"nine point six seven"`, `"two for twenty-nine"`, or hyphenated bowling figures like `"29-2"`.
- **Two allowed players in one summary line:** `InningsSummary` verification allows both team `runs` and `topBatterRuns` (and `teamWickets`/`topBowlerWickets`), so a highlight mentioning two allowed players and swapping their individual stats can slip past slot checks.
- **Misspellings, non-English numbers & Roman numerals:** does not catch typos (`"fourty"`), Hindi/Hinglish numbers (`"char"`, `"chakka"`), or Roman numerals (`"IV"`, `"X"`).
- **Non-roster player names:** blocks disallowed names from the match's roster list, not arbitrary made-up or external cricketer names outside that roster.
- **Allowlist trade-offs:** skips common pronoun uses of `"one"` (`"this one"`, `"another one"`, `"no one"`, etc.) and allows `"4s"`/`"6s"` only when `fours`/`sixes` is non-zero in the structured facts.
