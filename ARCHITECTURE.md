# Krikbuzz Live — Architecture

## Overview
Krikbuzz Live is a real-time cricket match centre engineered around four hard constraints:
- **Sub-second delivery & gap-free recovery:** live deliveries fan out over plain WebSockets, and reconnecting fans catch up every missed ball in strict `seq` order with zero duplicates.
- **Server-authoritative correctness:** roles, over locks, legal-ball math, rate limits, and prediction scoring are enforced by PostgreSQL transactions and constraints — never trusted from the client.
- **Non-blocking, grounded AI:** Gemini calls run asynchronously with short timeouts, LRU caching, and deterministic fallbacks; the LLM never produces numbers or writes stats.
- **Zero-cost, always-on production deployment:** Vercel serves the PWA, Render Free hosts the Dockerized Spring Boot server (`512 MB RAM`), Neon Free provides non-expiring PostgreSQL in Singapore, and a 10-minute keep-alive ping keeps the simulator running continuously.

---

## 1. Detailed System & Production Topology

```mermaid
flowchart TB
  subgraph Edge["Client & Edge Layer"]
    USER["Fan / Admin Browser<br/>React 18 + TypeScript + PWA<br/>(sw.js cache · Wicket Alerts · Voice Mic)"]
    VERCEL["Vercel CDN<br/>krikbuzz-live-chi-vert.vercel.app<br/>Static Vite build (web/dist)"]
    CRON["cron-job.org<br/>GET /api/health every 10 min<br/>(Prevents Render 15-min sleep)"]
  end

  subgraph Backend["Render Free Docker — krikbuzz-server (Java 21 · Spring Boot 3.5 · -Xmx320m)"]
    direction TB

    subgraph Security["Security & Transport"]
      SEC["SecurityConfig + JwtAuthFilter<br/>HS256 JWT · BCrypt · CORS allowlist<br/>ROLE_FAN / ROLE_ADMIN"]
      REST["REST Controllers<br/>Auth · Match · Prediction · Chat · Ask · Summary"]
      WSH["MatchWebSocketHandler<br/>/ws?matchId=demo&since=seq"]
    end

    subgraph Core["Core Domain Services"]
      SIM["BallSimulator<br/>@Scheduled 2.5s tick<br/>Resumes from Postgres"]
      MS["MatchService<br/>FOR UPDATE · atomic last_seq<br/>Wides/no-balls · Cycle rollover"]
      PS["PredictionService<br/>Over lock · scored_overs guard<br/>10 exact / 3 adjacent / 0 miss"]
      CS["ChatService + ChatRateLimiter<br/>Sliding window: 5 msgs / 10s (429)"]
    end

    subgraph Realtime["Event & Fan-Out Layer"]
      EVT["Spring ApplicationEvent<br/>AFTER_COMMIT · BallRecordedEvent"]
      HUB["MatchHub (Plain WebSocket)<br/>Per-session buffer → replay → flush<br/>15s ping/pong · ConcurrentDecorator"]
      RELAY["RedisRelay (Optional G1)<br/>REDIS_ENABLED=true<br/>origin UUID echo guard"]
    end

    subgraph AI["AI & Guardrails (ai-commentary-* pool)"]
      COMM["CommentaryService<br/>@Async · LRU(256) · 1.5s limit<br/>\d+ grounding check + template"]
      SUMM["InningsSummaryService<br/>@Async on inningsEnded<br/>3 highlights · once per innings"]
      MOD["ModerationService<br/>Word-filter regex + Gemini<br/>Blocks abuse (HTTP 422)"]
      ASK["AskService<br/>Injection filter · Fixed QueryType enum<br/>Java computes all DB numbers"]
      GEM["GeminiClient<br/>HTTP client · 3s/4s timeouts<br/>Optional.empty() fallback"]
    end
  end

  subgraph Data["Persistence & External APIs (ap-southeast-1 Singapore)"]
    DB[("Neon PostgreSQL 16 (TLS)<br/>HikariCP max=5 · Flyway V1 & V2<br/>users · matches · balls · predictions<br/>scored_overs · chat_messages · innings_summaries")]
    GEMINI["Google Gemini API<br/>gemini-2.0-flash<br/>(Optional — safe fallbacks if unset)"]
    REDIS[("Redis 7 Pub/Sub<br/>Channel: krikbuzz:match-events<br/>(Only for 2-instance scaling)")]
  end

  VERCEL -->|"Serves SPA + sw.js"| USER
  USER -->|"HTTPS REST + Bearer JWT"| SEC
  USER <-->|"WSS JSON frames (ball, chat, commentary, summary)"| WSH
  CRON -.->|"HTTPS keep-alive"| REST

  SEC --> REST
  WSH --> HUB
  SIM -->|"bowlNext()"| MS
  REST --> MS
  REST --> PS
  REST --> CS
  REST --> ASK

  MS -->|"ACID tx + UPDATE RETURNING"| DB
  MS -->|"publish after commit"| EVT
  EVT --> HUB
  EVT --> PS
  EVT -.->|"@Async"| COMM
  EVT -.->|"@Async (inningsEnded)"| SUMM

  HUB -->|"SELECT seq > since"| DB
  PS -->|"FOR UPDATE + ON CONFLICT"| DB
  CS --> MOD
  CS -->|"Save approved only"| DB
  CS -->|"type: chat"| HUB
  COMM -->|"Save & patch"| DB
  COMM -->|"type: commentary"| HUB
  SUMM -->|"ON CONFLICT DO NOTHING"| DB
  SUMM -->|"type: innings_summary"| HUB
  ASK -->|"Read cycle balls"| DB

  MOD -.-> GEM
  COMM -.-> GEM
  SUMM -.-> GEM
  ASK -.-> GEM
  GEM -.->|"HTTPS JSON"| GEMINI

  HUB <-.->|"Pub/Sub (peer instances)"| RELAY
  RELAY <-.-> REDIS
```

---

## 2. WebSocket Connect, Replay & Deduplication Flow

A naive reconnect either queries Postgres *before* subscribing (losing live balls committed in between) or subscribes first without buffering (sending live balls out of order or twice). `MatchHub` eliminates both races:

```mermaid
sequenceDiagram
  autonumber
  participant C as Client (lastSeq = 5)
  participant H as MatchHub (per-client lock)
  participant DB as Neon PostgreSQL
  participant S as BallSimulator

  C->>H: Connect WSS /ws?matchId=demo&since=5
  activate H
  Note over H: Register session in subscriber set FIRST<br/>with buffering = true & lastSentSeq = 5
  H->>DB: SELECT * FROM balls WHERE match_id='demo' AND seq > 5 ORDER BY seq ASC
  par Live delivery arrives mid-replay
    S->>DB: Commit ball #7, #8 (atomic seq)
    S-->>H: AFTER_COMMIT BallRecordedEvent (#7, #8)
    Note over H: buffering == true → enqueue #7, #8 in client buffer
  and DB returns missed deliveries
    DB-->>H: Missed balls #6, #7
  end
  H->>C: Send ball #6 (lastSentSeq = 6)
  H->>C: Send ball #7 (lastSentSeq = 7)
  Note over H: synchronized(client): drain buffer<br/>skip #7 (seq <= 7), send #8, set buffering = false
  H->>C: Send ball #8 (lastSentSeq = 8)
  Note over C,H: Session is now LIVE — zero gaps, zero duplicates
  deactivate H
```

---

## 3. Database Schema (Entity-Relationship Diagram)

Managed strictly by **Flyway** (`V1__init.sql` and `V2__innings_summaries.sql`) with `hibernate.ddl-auto: validate`.

```mermaid
erDiagram
  users ||--o{ predictions : submits
  users ||--o{ chat_messages : posts
  matches ||--o{ balls : records
  matches ||--o{ predictions : accepts
  matches ||--o{ scored_overs : finalizes
  matches ||--o{ chat_messages : hosts
  matches ||--o{ innings_summaries : summarizes

  users {
    bigint id PK
    varchar email UK
    varchar password_hash "BCrypt"
    varchar name
    varchar role "FAN | ADMIN"
    timestamptz created_at
  }

  matches {
    varchar id PK "demo"
    varchar name
    varchar team_a
    varchar team_b
    int overs_per_innings
    varchar status "LIVE | PAUSED | COMPLETED"
    int cycle "Increments on loop"
    bigint last_seq "Atomic, monotonic forever"
    int current_innings "1 | 2"
    int target_runs "nullable"
    timestamptz updated_at
  }

  balls {
    bigint id PK
    varchar match_id FK
    bigint seq "UNIQUE with match_id"
    int cycle
    int innings
    int over_number "1-based"
    int legal_ball_in_over "0..6"
    int runs_off_bat
    int extra_runs
    int total_runs "CHECK sum"
    varchar extra_type "NONE|WIDE|NO_BALL|BYE|LEG_BYE"
    boolean is_legal "CHECK false for WD/NB"
    boolean is_wicket
    varchar wicket_type
    varchar batsman
    varchar bowler
    int score_runs "Running snapshot"
    int score_wickets "0..10"
    int innings_legal_balls
    text commentary
    varchar commentary_source "PENDING|AI|TEMPLATE"
  }

  predictions {
    bigint id PK
    bigint user_id FK
    varchar match_id FK
    int cycle
    int innings
    int over_number
    varchar bucket "0-5 | 6-10 | 11+"
    int points_awarded "0 | 3 | 10 | null"
    timestamptz scored_at
  }

  scored_overs {
    varchar match_id PK, FK
    int cycle PK
    int innings PK
    int over_number PK
    int total_runs
    varchar actual_bucket
    timestamptz scored_at
  }

  chat_messages {
    bigint id PK
    varchar match_id FK
    bigint user_id FK
    text text "1..500 chars"
    timestamptz created_at
  }

  innings_summaries {
    varchar match_id PK, FK
    int cycle PK
    int innings PK
    varchar batting_team
    varchar bowling_team
    int total_runs
    int wickets
    varchar overs
    jsonb highlights "3 grounded sentences"
    varchar source "AI | TEMPLATE"
  }
```

---

## 4. Key Design Decisions & Invariants
1. **Atomic monotonic `seq`:** Generated per match via `UPDATE matches SET last_seq = last_seq + 1, updated_at = NOW() WHERE id = :id RETURNING last_seq`. Because `seq` never resets when `cycle` increments, reconnecting clients never drop Cycle 2 balls as duplicates.
2. **Legal cricket math:** Wides and no-balls add runs (`runs_off_bat + extra_runs`) without incrementing `innings_legal_balls` or over numbers. Enforced in both `CricketMath` and a PostgreSQL `CHECK` constraint.
3. **Race-free predictions & once-per-over scoring:** `POST /predictions` locks the `matches` row (`PESSIMISTIC_WRITE`) to verify the over has not started; `UNIQUE (user_id, match_id, cycle, innings, over_number)` prevents duplicates. `INSERT INTO scored_overs ... ON CONFLICT DO NOTHING` guarantees each over is scored exactly once (`10` exact, `3` adjacent, `0` distance 2).
4. **Chat rate limit & moderation:** Thread-safe sliding window allows 5 messages per 10 seconds per `(user, match)` (`HTTP 429`). Blatant abuse is blocked by a local word-boundary filter before calling Gemini `ALLOW`/`BLOCK`; rejected text returns `HTTP 422` and is never persisted or broadcast.
5. **Non-blocking, grounded AI:**
   - **Commentary & innings summaries** run asynchronously (`@Async("aiExecutor")` + `AFTER_COMMIT`) with LRU caching (256 entries) and rate limiting. Every integer extracted via `\d+` (catching ordinals like `100th`) must exist in the delivery/innings facts; mismatches fall back to deterministic templates.
   - **Ask the match** blocks prompt injections and out-of-scope questions upfront. Gemini only returns a label from a fixed `QueryType` enum; application code reads PostgreSQL and formats every number.
6. **Horizontal scaling (`RedisRelay`):** When `REDIS_ENABLED=true`, instances relay live events via Redis channel `krikbuzz:match-events` with an `origin` instance UUID to prevent self-echo loops. Only one instance runs the simulator (`SIMULATOR_ENABLED=false` on peers).
7. **Deployment reliability:** `DataSourceConfig` accepts both `jdbc:postgresql://` and `postgresql://` URIs (URL-decoding credentials) with a small Hikari pool (`max=5`). Neon Free was chosen over Render Free Postgres because Render Free Postgres expires after 30 days.

### Trade-Offs
| Decision | Trade-Off Accepted | Rationale |
|---|---|---|
| Plain Spring WebSocket vs STOMP/Socket.IO | No built-in broker or room abstraction | Exact control over connect-time buffer → replay → flush ordering and raw JSON contract with minimal overhead |
| Pessimistic `FOR UPDATE` row lock per match | Serializes writes per match | Eliminates prediction-lock and sequence races completely; negligible cost at 1 ball / 2.5 s |
| In-memory `ChatRateLimiter` (single instance) | Does not share limits across instances | Zero Redis dependency for default single-instance deploy; straightforward upgrade to Redis sorted sets for G1+ |
| LLM intent classifier only (Ask the match) | Cannot answer open-ended trivia or follow-ups | Guarantees 0% hallucinated numbers and deterministic refusal of prompt injections |
| Render Free + Neon Free + 10-min cron ping | Relies on external ping to avoid 15-min cold starts; continuous writes consume Neon CU-hrs | Keeps total hosting cost at $0 with non-expiring Postgres past the submission window |
| Embedded PostgreSQL in Maven tests | Slower JVM test startup (~20 s) than H2 | Tests execute real PostgreSQL SQL (`RETURNING`, `ON CONFLICT`, `CHECK`, `jsonb`) with zero Docker dependency |

## 5. What Breaks First at 100,000 Fans
1. **Single WebSocket JVM:** Connection memory, file descriptors, and synchronous fan-out latency saturate first → scale out behind a load balancer with `RedisRelay`.
2. **Reconnect storms on Postgres:** Serve the last ~200 balls from a Redis/in-memory ring buffer and keep jittered exponential backoff on clients.
3. **Chat fan-out & distributed rate limiting:** Move `ChatRateLimiter` to Redis sorted sets/atomic counters, and batch or sample chat messages under peak load.

## 6. Live Verification
- **Frontend:** https://krikbuzz-live-chi-vert.vercel.app (`HTTP 200`)
- **Backend:** https://krikbuzz-server-i28m.onrender.com (`GET /api/health` → `{"status":"ok"}`)
- **Automated Tests:** `20/20` passing against embedded PostgreSQL 14.15 (Flyway `V1` & `V2`).
- **Live 50-Client WebSocket Test:** `50` clients, `10` mid-stream reconnects, `0` gaps, `0` duplicates.
