import type { ConnectionState, WsIncoming } from "../types";

const CONFIGURED_WS_BASE = (import.meta.env.VITE_WS_BASE_URL ?? "").replace(/\/$/, "");

function buildWsUrl(matchId: string, since: number): string {
  const base =
    CONFIGURED_WS_BASE ||
    `${window.location.protocol === "https:" ? "wss:" : "ws:"}//${window.location.host}`;
  return `${base}/ws?matchId=${encodeURIComponent(matchId)}&since=${since}`;
}

export interface MatchSocketOptions {
  matchId: string;
  initialSince: number;
  onMessage: (msg: WsIncoming) => void;
  onStateChange: (state: ConnectionState) => void;
}

export function connectMatchSocket(opts: MatchSocketOptions) {
  let lastSeq = Math.max(0, opts.initialSince);
  let closedByUser = false;
  let attempt = 0;
  let socket: WebSocket | null = null;
  let reconnectTimer: number | null = null;
  let pingTimer: number | null = null;

  function clearTimers() {
    if (reconnectTimer !== null) {
      window.clearTimeout(reconnectTimer);
      reconnectTimer = null;
    }
    if (pingTimer !== null) {
      window.clearInterval(pingTimer);
      pingTimer = null;
    }
  }

  function scheduleReconnect() {
    if (closedByUser) return;
    opts.onStateChange(navigator.onLine ? "reconnecting" : "offline");
    const delay = Math.min(8000, 600 * Math.pow(1.6, attempt)) + Math.floor(Math.random() * 400);
    attempt += 1;
    reconnectTimer = window.setTimeout(open, delay);
  }

  function open() {
    if (closedByUser) return;
    clearTimers();
    opts.onStateChange(attempt === 0 ? "connecting" : "reconnecting");
    const ws = new WebSocket(buildWsUrl(opts.matchId, lastSeq));
    socket = ws;

    ws.onopen = () => {
      attempt = 0;
      opts.onStateChange("live");
      pingTimer = window.setInterval(() => {
        if (ws.readyState === WebSocket.OPEN) {
          ws.send(JSON.stringify({ type: "ping" }));
        }
      }, 15000);
    };

    ws.onmessage = (event) => {
      try {
        const msg = JSON.parse(event.data) as WsIncoming;
        if (msg.type === "ball") {
          if (msg.seq <= lastSeq) return; // client-side dedupe safety net
          lastSeq = msg.seq;
        }
        opts.onMessage(msg);
      } catch {
        // ignore malformed frames
      }
    };

    ws.onerror = () => {
      ws.close();
    };

    ws.onclose = () => {
      clearTimers();
      if (!closedByUser) {
        scheduleReconnect();
      }
    };
  }

  const handleOnline = () => {
    if (!closedByUser && (!socket || socket.readyState === WebSocket.CLOSED)) {
      attempt = 0;
      open();
    }
  };
  const handleOffline = () => {
    if (!closedByUser) opts.onStateChange("offline");
  };

  window.addEventListener("online", handleOnline);
  window.addEventListener("offline", handleOffline);
  open();

  return {
    setLastSeq(seq: number) {
      if (seq > lastSeq) lastSeq = seq;
    },
    close() {
      closedByUser = true;
      clearTimers();
      window.removeEventListener("online", handleOnline);
      window.removeEventListener("offline", handleOffline);
      socket?.close();
    },
  };
}
