import { useCallback, useEffect, useRef, useState, type KeyboardEvent } from "react";
import { api } from "./api/client";
import { connectMatchSocket } from "./api/ws";
import { AskMatch } from "./components/AskMatch";
import { AuthModal } from "./components/AuthModal";
import { BallFeed } from "./components/BallFeed";
import { FanChat } from "./components/FanChat";
import { InningsSummaryCard } from "./components/InningsSummaryCard";
import { Predictions } from "./components/Predictions";
import { Scoreboard } from "./components/Scoreboard";
import type {
  AuthResponse,
  BallView,
  ChatMessageView,
  ConnectionState,
  InningsSummaryView,
  LeaderboardEntry,
  MatchView,
  PredictionView,
  User,
  WsIncoming,
} from "./types";

const MATCH_ID = "demo";
const CACHED_MATCH_KEY = "krikbuzz_last_match";
const TABS = [
  { id: "feed", label: "Live" },
  { id: "predict", label: "Predict" },
  { id: "chat", label: "Chat" },
  { id: "ask", label: "Ask" },
] as const;

type TabId = (typeof TABS)[number]["id"];

function loadStoredAuth(): { token: string | null; user: User | null } {
  try {
    const raw = localStorage.getItem("krikbuzz_auth");
    if (!raw) return { token: null, user: null };
    const parsed = JSON.parse(raw) as AuthResponse;
    return { token: parsed.token, user: parsed.user };
  } catch {
    return { token: null, user: null };
  }
}

function loadCachedMatch(): MatchView | null {
  try {
    const raw = localStorage.getItem(CACHED_MATCH_KEY);
    return raw ? (JSON.parse(raw) as MatchView) : null;
  } catch {
    return null;
  }
}

function notifyWicket(ball: BallView) {
  if (typeof window === "undefined" || !("Notification" in window)) return;
  if (Notification.permission !== "granted") return;
  const title = `WICKET! ${ball.scoreRuns}/${ball.scoreWickets} (${ball.overs})`;
  const body = `${ball.bowler} dismisses ${ball.batsman}${ball.wicketType ? ` (${ball.wicketType})` : ""}`;
  if ("serviceWorker" in navigator) {
    navigator.serviceWorker.ready
      .then((reg) => reg.showNotification(title, { body, icon: "/icon.svg", tag: `wicket-${ball.seq}` }))
      .catch(() => new Notification(title, { body }));
  } else {
    new Notification(title, { body });
  }
}

export default function App() {
  const initialAuth = loadStoredAuth();
  const [token, setToken] = useState<string | null>(initialAuth.token);
  const [user, setUser] = useState<User | null>(initialAuth.user);
  const [showAuth, setShowAuth] = useState(false);
  const [tab, setTab] = useState<TabId>("feed");
  const [isDesktop, setIsDesktop] = useState<boolean>(() =>
    typeof window !== "undefined" ? window.innerWidth >= 860 : false
  );

  const [match, setMatch] = useState<MatchView | null>(loadCachedMatch);
  const [balls, setBalls] = useState<BallView[]>([]);
  const [chat, setChat] = useState<ChatMessageView[]>([]);
  const [summaries, setSummaries] = useState<InningsSummaryView[]>([]);
  const [leaderboard, setLeaderboard] = useState<LeaderboardEntry[]>([]);
  const [myPredictions, setMyPredictions] = useState<PredictionView[]>([]);

  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [usingOfflineCache, setUsingOfflineCache] = useState(false);
  const [connectionState, setConnectionState] = useState<ConnectionState>("connecting");
  const [simulating, setSimulating] = useState(false);
  const [alertsEnabled, setAlertsEnabled] = useState<boolean>(() => {
    try {
      return typeof window !== "undefined" && localStorage.getItem("krikbuzz_alerts") === "1";
    } catch {
      return false;
    }
  });

  const alertsRef = useRef(alertsEnabled);
  alertsRef.current = alertsEnabled;
  const socketRef = useRef<ReturnType<typeof connectMatchSocket> | null>(null);

  useEffect(() => {
    const onResize = () => setIsDesktop(window.innerWidth >= 860);
    window.addEventListener("resize", onResize);
    return () => window.removeEventListener("resize", onResize);
  }, []);

  const persistMatch = useCallback((m: MatchView) => {
    try {
      localStorage.setItem(CACHED_MATCH_KEY, JSON.stringify(m));
    } catch {
      // ignore storage quota errors
    }
  }, []);

  const refreshMatch = useCallback(async () => {
    try {
      const list = await api.matches();
      const found = list.find((m) => m.id === MATCH_ID) ?? list[0] ?? null;
      if (found) {
        setMatch(found);
        persistMatch(found);
      }
    } catch {
      // handled by initial loader / offline banner
    }
  }, [persistMatch]);

  const refreshPredictionsAndBoard = useCallback(async () => {
    try {
      const board = await api.leaderboard(MATCH_ID);
      setLeaderboard(board);
      if (token) {
        const mine = await api.myPredictions(MATCH_ID, token);
        setMyPredictions(mine);
      } else {
        setMyPredictions([]);
      }
    } catch {
      // silent refresh failure
    }
  }, [token]);

  useEffect(() => {
    let cancelled = false;

    async function bootstrap() {
      setLoading(true);
      setError(null);
      setUsingOfflineCache(false);
      try {
        // Fetch match metadata first so we only download the latest 40 deliveries,
        // keeping initial load tiny even after thousands of looping demo balls.
        const matchesRes = await api.matches();
        if (cancelled) return;

        const currentMatch = matchesRes.find((m) => m.id === MATCH_ID) ?? matchesRes[0] ?? null;
        if (currentMatch) {
          setMatch(currentMatch);
          persistMatch(currentMatch);
        }
        const tailSince = currentMatch ? Math.max(0, currentMatch.lastSeq - 40) : 0;

        const [ballsRes, chatRes, boardRes, summaryRes] = await Promise.all([
          api.ballsSince(MATCH_ID, tailSince),
          api.chatHistory(MATCH_ID),
          api.leaderboard(MATCH_ID),
          api.summaries(MATCH_ID),
        ]);
        if (cancelled) return;

        setBalls([...ballsRes.balls].reverse());
        setChat(chatRes);
        setLeaderboard(boardRes);
        setSummaries(summaryRes);
        const initialSince = ballsRes.balls.length
          ? ballsRes.balls[ballsRes.balls.length - 1].seq
          : currentMatch?.lastSeq ?? 0;

        socketRef.current?.close();
        socketRef.current = connectMatchSocket({
          matchId: MATCH_ID,
          initialSince,
          onStateChange: (state) => {
            if (!cancelled) setConnectionState(state);
          },
          onMessage: (msg: WsIncoming) => {
            if (cancelled) return;
            if (msg.type === "ball") {
              setBalls((prev) => (prev.some((b) => b.seq === msg.seq) ? prev : [msg, ...prev]));
              setMatch((prev) => {
                if (!prev) return prev;
                const next: MatchView = {
                  ...prev,
                  runs: msg.scoreRuns,
                  wickets: msg.scoreWickets,
                  legalBalls: msg.legalBalls,
                  overs: msg.overs,
                  runRate: msg.runRate,
                  cycle: msg.cycle,
                  currentInnings: msg.innings,
                  lastSeq: Math.max(prev.lastSeq, msg.seq),
                };
                persistMatch(next);
                return next;
              });
              if (msg.wicket && alertsRef.current) {
                notifyWicket(msg);
              }
              if (msg.legalBalls % 6 === 0 || msg.scoreWickets === 10) {
                void refreshMatch();
              }
            } else if (msg.type === "commentary") {
              setBalls((prev) =>
                prev.map((b) =>
                  b.seq === msg.seq
                    ? { ...b, commentary: msg.text, commentarySource: msg.source }
                    : b
                )
              );
            } else if (msg.type === "chat") {
              setChat((prev) => (prev.some((c) => c.id === msg.id) ? prev : [...prev.slice(-99), msg]));
            } else if (msg.type === "innings_summary") {
              setSummaries((prev) => {
                const exists = prev.some(
                  (s) => s.cycle === msg.cycle && s.innings === msg.innings
                );
                return exists ? prev : [msg, ...prev.slice(0, 5)];
              });
            } else if (msg.type === "leaderboard_updated") {
              void refreshPredictionsAndBoard();
              void refreshMatch();
            }
          },
        });
      } catch (err) {
        if (!cancelled) {
          const cached = loadCachedMatch();
          if (cached) {
            setMatch(cached);
            setUsingOfflineCache(true);
          } else {
            setError(err instanceof Error ? err.message : "Unable to connect to the live match server.");
          }
          setConnectionState("offline");
        }
      } finally {
        if (!cancelled) setLoading(false);
      }
    }

    void bootstrap();
    return () => {
      cancelled = true;
      socketRef.current?.close();
    };
  }, [persistMatch, refreshMatch, refreshPredictionsAndBoard]);

  useEffect(() => {
    void refreshPredictionsAndBoard();
  }, [token, refreshPredictionsAndBoard]);

  function handleAuth(auth: AuthResponse) {
    setToken(auth.token);
    setUser(auth.user);
    try {
      localStorage.setItem("krikbuzz_auth", JSON.stringify(auth));
    } catch {
      // ignore storage errors in strict privacy mode
    }
  }

  function handleLogout() {
    setToken(null);
    setUser(null);
    setMyPredictions([]);
    try {
      localStorage.removeItem("krikbuzz_auth");
    } catch {
      // ignore
    }
  }

  async function handleSimulate() {
    if (!token) return;
    setSimulating(true);
    try {
      await api.simulate(MATCH_ID, token);
      void refreshMatch();
    } catch {
      // handled cleanly via scoreboard state
    } finally {
      setSimulating(false);
    }
  }

  async function handleToggleAlerts() {
    if (alertsEnabled) {
      setAlertsEnabled(false);
      try { localStorage.setItem("krikbuzz_alerts", "0"); } catch {}
      return;
    }
    if (!("Notification" in window)) {
      setError("Browser notifications are not supported on this device.");
      return;
    }
    const perm =
      Notification.permission === "granted"
        ? "granted"
        : await Notification.requestPermission();
    if (perm === "granted") {
      setAlertsEnabled(true);
      try { localStorage.setItem("krikbuzz_alerts", "1"); } catch {}
    } else {
      setError("Notification permission was blocked in browser settings.");
    }
  }

  function handleTabKeyDown(e: KeyboardEvent<HTMLButtonElement>, idx: number) {
    if (e.key === "ArrowRight") {
      e.preventDefault();
      setTab(TABS[(idx + 1) % TABS.length].id);
    } else if (e.key === "ArrowLeft") {
      e.preventDefault();
      setTab(TABS[(idx - 1 + TABS.length) % TABS.length].id);
    }
  }

  return (
    <div className="page-wrap">
      <Scoreboard
        match={match}
        recentBalls={balls}
        connectionState={connectionState}
        user={user}
        onOpenAuth={() => setShowAuth(true)}
        onLogout={handleLogout}
        onSimulateBall={handleSimulate}
        simulating={simulating}
        alertsEnabled={alertsEnabled}
        onToggleAlerts={() => void handleToggleAlerts()}
      />

      {usingOfflineCache && (
        <div className="notice warn" role="status" aria-live="polite">
          <div className="container">
            Offline — showing your last saved scorecard. Live updates resume when reconnected.
          </div>
        </div>
      )}

      {connectionState === "reconnecting" && (
        <div className="notice warn" role="status" aria-live="polite">
          <div className="container">
            Reconnecting to live feed… missed balls will catch up automatically.
          </div>
        </div>
      )}

      {error && (
        <div className="notice error" role="alert">
          <div className="container">{error}</div>
        </div>
      )}

      <nav className="mobile-tabs" role="tablist" aria-label="Match centre sections">
        {TABS.map((t, idx) => (
          <button
            key={t.id}
            type="button"
            role="tab"
            id={`tab-${t.id}`}
            aria-selected={tab === t.id}
            aria-controls={`panel-${t.id}`}
            tabIndex={tab === t.id ? 0 : -1}
            className={`tab-btn ${tab === t.id ? "active" : ""}`}
            onClick={() => setTab(t.id)}
            onKeyDown={(e) => handleTabKeyDown(e, idx)}
          >
            {t.label}
          </button>
        ))}
      </nav>

      <main className="workspace container">
        {isDesktop ? (
          <div className="main-grid">
            <div className="stack-gap">
              <AskMatch matchId={MATCH_ID} />
              <InningsSummaryCard summaries={summaries} />
              <BallFeed balls={balls} loading={loading} />
            </div>
            <aside className="sidebar-stack" aria-label="Match polls and fan thread">
              <Predictions
                match={match}
                token={token}
                user={user}
                myPredictions={myPredictions}
                leaderboard={leaderboard}
                onRefresh={() => void refreshPredictionsAndBoard()}
                onOpenAuth={() => setShowAuth(true)}
              />
              <FanChat
                matchId={MATCH_ID}
                messages={chat}
                token={token}
                user={user}
                loading={loading}
                onOpenAuth={() => setShowAuth(true)}
              />
            </aside>
          </div>
        ) : (
          <div id={`panel-${tab}`} role="tabpanel" aria-labelledby={`tab-${tab}`}>
            {tab === "feed" && (
              <div className="stack-gap">
                <InningsSummaryCard summaries={summaries} />
                <BallFeed balls={balls} loading={loading} />
              </div>
            )}
            {tab === "predict" && (
              <Predictions
                match={match}
                token={token}
                user={user}
                myPredictions={myPredictions}
                leaderboard={leaderboard}
                onRefresh={() => void refreshPredictionsAndBoard()}
                onOpenAuth={() => setShowAuth(true)}
              />
            )}
            {tab === "chat" && (
              <FanChat
                matchId={MATCH_ID}
                messages={chat}
                token={token}
                user={user}
                loading={loading}
                onOpenAuth={() => setShowAuth(true)}
              />
            )}
            {tab === "ask" && <AskMatch matchId={MATCH_ID} />}
          </div>
        )}
      </main>

      <footer className="site-footer">
        <div className="container">
          Krikbuzz Live · Real-time cricket scores, commentary, predictions, and moderated fan chat.
        </div>
      </footer>

      {showAuth && <AuthModal onClose={() => setShowAuth(false)} onAuth={handleAuth} />}
    </div>
  );
}
