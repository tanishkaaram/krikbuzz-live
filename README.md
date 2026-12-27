# Krikbuzz Live

Real-time cricket match centre with live WebSocket delivery replay, over predictions and leaderboard, moderated fan chat, and grounded AI commentary and Q&A.

## Features
- **Auth & Roles:** Signup/login with BCrypt and HS256 JWT (`FAN`/`ADMIN`). Public signup ignores any client-supplied role. One admin account seeded from environment variables.
- **Live Match Simulator & Scoreboard:** Always-live `demo` match (2 innings, wides, no-balls, wickets) bowling every 2.5 seconds, looping across cycles while keeping `seq` strictly monotonic and resuming from PostgreSQL after restarts.
- **Realtime WebSocket Hub:** Plain Spring WebSocket at `/ws?matchId=<id>&since=<seq>` with connect-time buffering, DB replay, duplicate-free flushing, ping/pong heartbeats, and auto-reconnect in the client.
- **Predictions & Leaderboard:** Pre-over bucket predictions (`0-5`, `6-10`, `11+`), server-side locking once the over begins, unique constraint per user/match/cycle/innings/over, once-per-over scoring (`10` exact, `3` adjacent, `0` otherwise), and live leaderboard updates.
- **Moderated Fan Chat:** Realtime chat per match with sliding-window rate limiting (`5` messages per `10s`, HTTP `429`) and Gemini moderation returning HTTP `422` with a local word-filter fallback.
- **Grounded AI:** Async, LRU-cached, rate-limited ball commentary with numeric verification and template fallback. "Ask the match" lets the LLM only pick a query type from a fixed enum; code reads all numbers from PostgreSQL and refuses unsupported/trick questions. Also generates a grounded 3-highlight innings summary whenever an innings ends (`V2__innings_summaries.sql`).
- **2-Instance Scaling (Redis pub/sub):** Optional `RedisRelay` enabled with `REDIS_ENABLED=true` relays live balls, chat, commentary, leaderboard updates, and summaries across instances without echo loops.
- **PWA, Wicket Alerts & Voice Ask:** Installable web app (`manifest.json`, `sw.js`) with offline scorecard caching, opt-in browser wicket notifications, and Web Speech API voice input for "Ask the match".
- **Responsive Editorial UI:** Full-width 2-column desktop match centre and 4-tab mobile layout (`Live`, `Predict`, `Chat`, `Ask`) with loading, empty, error, offline, and reconnecting states, keyboard tab navigation, and `aria-live` scoreboard updates.

## Architecture

> See [ARCHITECTURE.md](ARCHITECTURE.md) for the WebSocket replay sequence diagram, full database ER diagram, and scaling deep dive.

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
      COMM["CommentaryService<br/>@Async · LRU(256) · 1.5s limit<br/>Numeric grounding check + template"]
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

## API Contract
| Endpoint | Auth | Notes |
|---|---|---|
| `GET /api/health` | Public | Returns `{"status":"ok"}` |
| `POST /api/auth/signup` | Public | `{email, password, name}` → `{token, user}` (always `fan`) |
| `POST /api/auth/login` | Public | `{email, password}` → `{token, user}` |
| `GET /api/matches` | Public | Live scoreboard snapshot for all matches |
| `GET /api/matches/:id/balls?since=<seq>` | Public | Returns `{"balls":[...]}` after `seq` in ascending order |
| `WS /ws?matchId=<id>&since=<seq>` | Public | Replays missed balls, then streams live `"type":"ball"` messages |
| `POST /api/matches/:id/predictions` | Bearer JWT | `{innings, over, bucket}` (`0-5`, `6-10`, `11+`) |
| `GET /api/matches/:id/predictions/me` | Bearer JWT | Logged-in user's recent predictions |
| `GET /api/matches/:id/leaderboard` | Public | Ranked fan scores from PostgreSQL |
| `GET /api/matches/:id/chat` | Public | Recent 50 approved chat messages |
| `POST /api/matches/:id/chat` | Bearer JWT | `{text}` — 5/10s limit (`429`), moderation block (`422`) |
| `POST /api/matches/:id/ask` | Public | `{question}` → `{"answer":"..."}` strictly from DB |
| `GET /api/matches/:id/summaries` | Public | Latest completed innings summaries (3 grounded highlights each) |
| `POST /api/matches/:id/simulate` | Admin JWT | Records next random or custom delivery |

## Local Setup
1. Copy `.env.example` to `.env` and fill in your secrets (never commit `.env`):
   ```bash
   cp .env.example .env
   ```
2. Start PostgreSQL:
   ```bash
   docker compose up -d
   ```
3. Run the backend (Java 21+, Maven 3.9+):
   ```bash
   cd server
   mvn spring-boot:run
   ```
   Flyway applies `V1__init.sql` and `V2__innings_summaries.sql` automatically, reads local `.env` if present, and seeds the `demo` match and admin user.
   *(To test 2-instance WebSocket scaling locally, run `docker compose --profile scale up -d` and start two server instances on different ports with `REDIS_ENABLED=true`.)*
4. Run the frontend (Node 20+):
   ```bash
   cd web
   npm install
   npm run dev
   ```
   Open `http://localhost:5173`. Vite proxies `/api` and `/ws` to `http://localhost:8080`.

## Running Tests
Backend tests spin up an embedded PostgreSQL instance automatically (no Docker needed):
```bash
cd server
mvn test
```

Frontend type-check and production build:
```bash
cd web
npm run build
```

### 50-Client WebSocket Load Test
With the server running locally or deployed:
```bash
node scripts/ws-load-test.mjs \
  --ws ws://localhost:8080/ws \
  --api http://localhost:8080 \
  --match demo \
  --clients 50 \
  --duration 15
```
For a live HTTPS deployment, pass `wss://<server-host>/ws` and `https://<server-host>`.

## Live Deployment
- **Frontend (Vercel):** https://krikbuzz-live-chi-vert.vercel.app
- **Backend (Render + Neon Postgres):** https://krikbuzz-server-i28m.onrender.com
- **Health Check:** https://krikbuzz-server-i28m.onrender.com/api/health

## Deployment
- **Backend (Render / Railway / Fly.io):** Deploy `server/` using `server/Dockerfile` (or the included `render.yaml` Blueprint). Set `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD`, `JWT_SECRET`, `ADMIN_EMAIL`, `ADMIN_PASSWORD`, `CORS_ALLOWED_ORIGINS` (your Vercel URL), and optional `GEMINI_API_KEY`.
- **Frontend (Vercel):** Import the repo with **Root Directory** set to `web` (`web/vercel.json` handles SPA rewrites). Set `VITE_API_BASE_URL=https://<server-host>` and `VITE_WS_BASE_URL=wss://<server-host>`.

> Note: Render free Postgres supplies a `postgres://` URL; convert it to `jdbc:postgresql://<host>:<port>/<db>` if configuring `DATABASE_URL` manually for Spring Boot.

## Walkthrough Notes
### How a reconnecting fan gets missed balls
The client connects to `/ws?matchId=demo&since=<lastSeq>`. `MatchHub` registers the session in buffering mode **before** querying PostgreSQL for `seq > since`, streams the missed rows in ascending order, then flushes buffered live balls while skipping any `seq <= lastSentSeq`, and finally switches the session to live delivery.

### How the AI is prevented from inventing stats
For **Ask the match**, Gemini only selects a label from a fixed `QueryType` enum (`CURRENT_SCORE`, `TOP_SCORER`, `BEST_BOWLER`, `WICKETS_LIST`, `RUN_RATE`, `LAST_OVER`, `EXTRAS_COUNT`, `TARGET_INFO`, or `UNSUPPORTED`). Application code queries PostgreSQL and writes every number in the reply. For **ball commentary**, every integer extracted from Gemini's sentence (`\d+`) is checked against the ball's actual fields; any mismatch falls back to a deterministic template.

### What breaks first at 100,000 fans
A single WebSocket JVM hits connection, memory, and fan-out latency limits first. Scale horizontally behind a load balancer using Redis pub/sub to relay deliveries across instances. Next bottlenecks are reconnect storms hitting PostgreSQL (mitigate with a short in-memory/Redis ring buffer of recent balls plus jittered reconnect backoff) and unbounded chat fan-out (mitigate with batching or sampling).

## Verification Results
- **Live 50-Client WebSocket Test (`wss://krikbuzz-server-i28m.onrender.com/ws`, 15 s, 10 mid-stream reconnects):**
  - `50` clients connected, `10` reconnected mid-stream
  - `minBallsReceived`: `5`
  - `totalDuplicates`: `0`
  - `totalGaps`: `0`
  - Result: **PASS**
- **Backend (`mvn test` against embedded PostgreSQL 14.15 + Flyway `V1` & `V2`):**
  - `20/20` tests passing across `AuthControllerTest` (3), `CricketMathTest` (4), `MatchControllerTest` (2), `WebSocketReplayTest` (2 — 50 concurrent clients under 1 s, zero gaps/duplicates, reconnect replay, heartbeat), `PredictionAndChatTest` (2), `AiFeaturesTest` (2), `InningsSummaryAndRelayTest` (2 — 3-highlight summary stored once per innings + Redis relay self-echo skip and remote forward), and `DataSourceConfigTest` (3)
- **Frontend (`npm run build`):** TypeScript check and Vite production bundle succeeded cleanly (`dist/assets/index-D_3yB-X2.js` 169.46 kB, CSS 13.80 kB).
