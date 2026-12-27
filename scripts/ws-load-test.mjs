/**
 * 50-client WebSocket verification script (Node 22+ built-in WebSocket).
 * Usage:
 *   node scripts/ws-load-test.mjs --ws wss://your-server.example/ws --api https://your-server.example --match demo --clients 50 --duration 15
 */

const args = Object.fromEntries(
  process.argv.slice(2).reduce((acc, cur, idx, arr) => {
    if (cur.startsWith("--") && arr[idx + 1] && !arr[idx + 1].startsWith("--")) {
      acc.push([cur.slice(2), arr[idx + 1]]);
    }
    return acc;
  }, [])
);

const WS_BASE = (args.ws || process.env.WS_URL || "ws://localhost:8080/ws").replace(/\/$/, "");
const API_BASE = (args.api || process.env.API_URL || "http://localhost:8080").replace(/\/$/, "");
const MATCH_ID = args.match || "demo";
const CLIENT_COUNT = Number(args.clients || 50);
const DURATION_SEC = Number(args.duration || 12);

async function getLatestSeq() {
  const res = await fetch(`${API_BASE}/api/matches`);
  if (!res.ok) throw new Error(`GET /api/matches failed: ${res.status}`);
  const matches = await res.json();
  const match = matches.find((m) => m.id === MATCH_ID);
  if (!match) throw new Error(`Match ${MATCH_ID} not found`);
  return match.lastSeq ?? 0;
}

function createClient(id, startSince, reconnectAfterBalls) {
  const state = {
    id,
    lastSeq: startSince,
    received: [],
    latenciesMs: [],
    duplicates: 0,
    gaps: 0,
    reconnected: false,
    ws: null,
  };

  function connect() {
    const url = `${WS_BASE}?matchId=${encodeURIComponent(MATCH_ID)}&since=${state.lastSeq}`;
    const ws = new WebSocket(url);
    state.ws = ws;

    ws.onmessage = (event) => {
      let msg;
      try {
        msg = JSON.parse(event.data);
      } catch {
        return;
      }
      if (msg.type !== "ball") return;
      const now = Date.now();
      const seq = Number(msg.seq);

      if (seq <= state.lastSeq) {
        state.duplicates++;
        return;
      }
      if (state.received.length > 0 && seq !== state.lastSeq + 1) {
        state.gaps++;
      }
      state.lastSeq = seq;
      state.received.push(seq);

      if (msg.createdAt) {
        const latency = now - Date.parse(msg.createdAt);
        if (Number.isFinite(latency)) state.latenciesMs.push(latency);
      }

      // Force a mid-stream reconnect test on selected clients
      if (!state.reconnected && reconnectAfterBalls && state.received.length === reconnectAfterBalls) {
        state.reconnected = true;
        ws.close();
        setTimeout(connect, 1200);
      }
    };
  }

  connect();
  return state;
}

async function main() {
  const baselineSeq = await getLatestSeq();
  const startSince = Math.max(0, baselineSeq - 2);
  console.log(`Starting ${CLIENT_COUNT} clients on ${WS_BASE}?matchId=${MATCH_ID}&since=${startSince} for ${DURATION_SEC}s...`);

  const clients = [];
  for (let i = 0; i < CLIENT_COUNT; i++) {
    // 10 clients drop & reconnect mid-test to verify replay without gaps/dupes
    const reconnectAt = i < 10 ? 2 : 0;
    clients.push(createClient(i, startSince, reconnectAt));
  }

  await new Promise((r) => setTimeout(r, DURATION_SEC * 1000));
  for (const c of clients) {
    try { c.ws?.close(); } catch {}
  }

  const allLatencies = clients.flatMap((c) => c.latenciesMs).sort((a, b) => a - b);
  const p95 = allLatencies.length ? allLatencies[Math.floor(allLatencies.length * 0.95)] : 0;
  const maxLatency = allLatencies.length ? allLatencies[allLatencies.length - 1] : 0;
  const totalDupes = clients.reduce((s, c) => s + c.duplicates, 0);
  const totalGaps = clients.reduce((s, c) => s + c.gaps, 0);
  const minReceived = Math.min(...clients.map((c) => c.received.length));
  const reconnectedCount = clients.filter((c) => c.reconnected).length;

  console.log(JSON.stringify({
    clients: CLIENT_COUNT,
    reconnectedClients: reconnectedCount,
    minBallsReceived: minReceived,
    totalDuplicates: totalDupes,
    totalGaps: totalGaps,
    p95LatencyMs: p95,
    maxLatencyMs: maxLatency,
  }, null, 2));

  if (totalDupes > 0 || totalGaps > 0 || minReceived === 0) {
    console.error("FAIL: gaps, duplicates, or zero balls received.");
    process.exit(1);
  }
  console.log("PASS: 50-client WS check succeeded with zero gaps and zero duplicates.");
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
