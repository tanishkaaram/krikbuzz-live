# Krikbuzz Live — Architecture

## Overview
Krikbuzz Live is a real-time cricket match centre designed to keep scores accurate to the ball, recover cleanly from mobile reconnects, enforce server-side rules for predictions and chat, and prevent AI features from hallucinating statistics or blocking live broadcasts.

## System Topology
```mermaid
flowchart LR
  subgraph Client["Client & Edge"]
    B["Browser / PWA (React + TS)"]
    V["Vercel CDN (web/)"]
    C["cron-job.org (10-min ping)"]
  end

  subgraph Server["Render Docker — Spring Boot 3.5 (Java 21)"]
    API["REST API + JWT Security"]
    WS["MatchHub (Plain WebSocket)"]
    SIM["BallSimulator (2.5s loop)"]
    PRED["PredictionService"]
    AI["Async AI Executor (Commentary + Summary)"]
    ASK["AskService & ModerationService"]
  end

  subgraph Data["Data & External Services"]
    DB[("Neon PostgreSQL — Flyway V1 & V2")]
    G["Google Gemini API"]
    R[("Redis Pub/Sub (Optional G1)")]
  end

  V --> B
  B -->|HTTPS| API
  B <-->|"WSS /ws?matchId=demo&since=seq"| WS
  C -.->|GET /api/health| API
  SIM --> API
  API --> DB
  PRED --> DB
  WS --> DB
  AI -.async.-> G
  ASK -.optional.-> G
  WS <-.REDIS_ENABLED=true.-> R
```

## Components
- **Frontend (`web/`):** React 18, Vite, and TypeScript. Editorial 2-column desktop layout (`>= 860px`) collapsing into a 4-tab mobile layout (`Live`, `Predict`, `Chat`, `Ask`). Includes a network-first Service Worker (`sw.js`) and `localStorage` cache for offline scorecard viewing, opt-in browser wicket notifications, and Web Speech API voice input for Ask the match.
- **API & Auth (`server/`):** Spring Boot 3.5 (Java 21), Spring Security stateless HS256 JWT, BCrypt hashing. Public signup omits any `role` field and always assigns `FAN`. Admin endpoints (`POST /api/matches/{id}/simulate`) enforce `ROLE_ADMIN`.
- **Database (`PostgreSQL` + `Flyway`):** Managed by `V1__init.sql` (`users`, `matches`, `balls`, `predictions`, `scored_overs`, `chat_messages`) and `V2__innings_summaries.sql` (`innings_summaries`). Hibernate runs in `ddl-auto: validate` mode. `DataSourceConfig` accepts both `jdbc:postgresql://` and `postgresql://` URIs with a small Hikari pool (`max=5`).
- **Match Simulator (`simulator/`):** Runs every 2.5 seconds against match `demo` (5-over innings, 2 innings, wides, no-balls, wickets). Reads state from Postgres on every tick so it resumes seamlessly across restarts and loops endlessly by incrementing `cycle` while `last_seq` strictly increases forever.

## Key Design Decisions & Invariants
1. **Atomic monotonic `seq`:** Generated per match with `UPDATE matches SET last_seq = last_seq + 1, updated_at = NOW() WHERE id = :id RETURNING last_seq`. Clients never drop Cycle 2 balls as duplicates because `seq` never resets across cycles or restarts.
2. **Gap-free, duplicate-free WebSocket replay (`MatchHub`):**
   - Plain Spring WebSocket (`TextWebSocketHandler`, not STOMP) mounted at `/ws?matchId=<id>&since=<seq>`.
   - On connect, the session is registered in **buffering mode** *before* querying Postgres for `seq > since`.
   - Missed balls are streamed in ascending `seq` order while tracking `lastSentSeq`.
   - Buffered live balls are drained under a per-client lock, skipping any `seq <= lastSentSeq`, then the session transitions to live delivery.
   - Each session uses `ConcurrentWebSocketSessionDecorator` plus 15-second ping/pong heartbeats. The frontend reconnects with jittered exponential backoff and client-side `lastSeq` deduplication.
3. **Legal cricket math:** Wides and no-balls add runs (`runs_off_bat + extra_runs`) but are excluded from `innings_legal_balls` and over counts. Enforced both in `CricketMath` and via a PostgreSQL `CHECK` constraint.
4. **Race-free predictions & once-per-over scoring:** `POST /predictions` acquires a `PESSIMISTIC_WRITE` lock on the `matches` row to verify the over has not started; a `UNIQUE (user_id, match_id, cycle, innings, over_number)` constraint blocks duplicates. On over completion, `INSERT INTO scored_overs ... ON CONFLICT DO NOTHING` guarantees each over is scored exactly once (`10` exact, `3` adjacent, `0` distance 2).
5. **Chat rate limit & moderation:** Synchronized sliding-window deque limits each `(user, match)` to 5 messages per 10 seconds (`HTTP 429`). Moderation applies a fast local word-boundary filter followed by Gemini `ALLOW`/`BLOCK`; abusive text returns `HTTP 422` and is never stored or broadcast.
6. **Non-blocking, grounded AI:**
   - **Ball commentary & innings summaries** run asynchronously (`@Async("aiExecutor")` + `@TransactionalEventListener(AFTER_COMMIT)`) with LRU caching (256 entries) and rate limiting. Every integer extracted via `\d+` (catching ordinals like `100th`) must match the ball/innings facts; mismatches fall back to deterministic templates.
   - **Ask the match** rejects prompt injections and out-of-scope questions upfront. Gemini only selects a label from a fixed `QueryType` enum; application code queries Postgres and writes every number in the final answer.
7. **Horizontal scaling (`RedisRelay`):** When `REDIS_ENABLED=true`, instances share live events over Redis pub/sub channel `krikbuzz:match-events`, running the simulator on only one instance (`SIMULATOR_ENABLED=false` on peers). Messages carry an `origin` instance UUID so instances skip their own echoes.

## What Breaks First at 100,000 Fans
1. **Single WebSocket JVM:** Connection memory, file descriptors, and synchronous fan-out latency saturate first. Mitigate by running multiple instances behind a load balancer with `RedisRelay`.
2. **Reconnect storms on Postgres:** Serve recent deliveries from a Redis/in-memory ring buffer and rely on jittered exponential backoff on clients.
3. **Chat fan-out & distributed rate limiting:** Move `ChatRateLimiter` from in-memory deques to Redis atomic counters/sorted sets, and batch or sample chat broadcasts under heavy load.

## Live Verification
- **Frontend:** https://krikbuzz-live-chi-vert.vercel.app (`HTTP 200`)
- **Backend:** https://krikbuzz-server-i28m.onrender.com (`GET /api/health` → `{"status":"ok"}`)
- **Automated Tests:** `20/20` passing against embedded PostgreSQL 14.15 (Flyway `V1` & `V2`).
- **Live 50-Client WebSocket Test:** `50` clients, `10` mid-stream reconnects, `0` gaps, `0` duplicates.
