# Krikbuzz Live

Real-time cricket match centre with live WebSocket delivery replay, over predictions and leaderboard, moderated fan chat, and grounded AI commentary and Q&A.

## Features
- **Auth & Roles:** Signup/login with BCrypt and HS256 JWT (`FAN`/`ADMIN`). Public signup ignores any client-supplied role. One admin account seeded from environment variables.
- **Live Match Simulator & Scoreboard:** Always-live `demo` match (2 innings, wides, no-balls, wickets) bowling every 2.5 seconds, looping across cycles while keeping `seq` strictly monotonic and resuming from PostgreSQL after restarts.
- **Realtime WebSocket Hub:** Plain Spring WebSocket at `/ws?matchId=<id>&since=<seq>` with connect-time buffering, DB replay, duplicate-free flushing, ping/pong heartbeats, and auto-reconnect in the client.
- **Predictions & Leaderboard:** Pre-over bucket predictions (`0-5`, `6-10`, `11+`), server-side locking once the over begins, unique constraint per user/match/cycle/innings/over, once-per-over scoring (`10` exact, `3` adjacent, `0` otherwise), and live leaderboard updates.
- **Moderated Fan Chat:** Realtime chat per match with sliding-window rate limiting (`5` messages per `10s`, HTTP `429`) and Gemini moderation returning HTTP `422` with a local word-filter fallback.
- **Grounded AI:** Async, LRU-cached, rate-limited ball commentary with numeric verification and template fallback. "Ask the match" lets the LLM only pick a query type from a fixed enum; code reads all numbers from PostgreSQL and refuses unsupported/trick questions.
- **Mobile-first UI:** Responsive React + Vite + TypeScript client with loading, empty, error, and reconnecting states, keyboard tab navigation, and `aria-live` scoreboard updates.

## Architecture
```mermaid
flowchart LR
  S[Ball Simulator] --> DB[(PostgreSQL)]
  S --> H[WebSocket Hub]
  H --> C[Web Clients]
  C --> API[Spring Boot REST API]
  API --> DB
  S -.async.-> AI[Gemini API]
  API -.optional.-> AI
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
   Flyway applies `V1__init.sql` automatically and seeds the `demo` match and admin user.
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
- **Backend (`mvn test` against embedded PostgreSQL 14.15 + Flyway `V1__init.sql`):**
  - `AuthControllerTest` (3/3): health, signup ignores role + BCrypt hash, duplicate `409`, login `401`/`200`, admin seed, `401`/`403` role enforcement
  - `CricketMathTest` (4/4): legal overs, run rate, wides/no-balls, bucket mapping
  - `MatchControllerTest` (2/2): runs, wickets, wides/no-balls, replay `?since=`, 2-innings rollover with monotonic `seq`
  - `WebSocketReplayTest` (2/2): 50 concurrent WebSocket clients receiving live deliveries under 1 s with zero gaps and zero duplicates, reconnect replay, ping/pong heartbeat, buffer overlap dedupe
  - `PredictionAndChatTest` (2/2): locking, duplicate `409`, once-per-over scoring (`10`/`3`/`0`), leaderboard ordering, moderation `422` (not persisted), chat rate limit `429` (5 per 10 s)
  - `AiFeaturesTest` (2/2): numeric grounding rejects ordinal hallucinations (`100th`) and falls back to template; Ask returns exact DB stats and refuses trick/prompt-injection questions
- **Frontend (`npm run build`):** TypeScript check and Vite production bundle succeeded cleanly (`dist/assets/index-0Wr-dWoX.js` 162.21 kB, CSS 7.61 kB).
- **Pending live verification:** Mobile 375px browser audit requires Chrome remote debugging (`chrome://inspect/#remote-debugging`); live deployment and running `scripts/ws-load-test.mjs` against the public URL are pending hosting credentials.
