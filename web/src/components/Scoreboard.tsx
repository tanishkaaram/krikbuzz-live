import type { BallView, ConnectionState, MatchView, User } from "../types";

interface ScoreboardProps {
  match: MatchView | null;
  recentBalls: BallView[];
  connectionState: ConnectionState;
  user: User | null;
  onOpenAuth: () => void;
  onLogout: () => void;
  onSimulateBall: () => void;
  simulating: boolean;
}

export function ballBadge(ball: BallView): { label: string; cls: string } {
  if (ball.wicket) return { label: "W", cls: "wicket" };
  if (ball.extraType === "wide") return { label: "WD", cls: "extra" };
  if (ball.extraType === "no_ball") return { label: "NB", cls: "extra" };
  if (ball.runsOffBat === 6) return { label: "6", cls: "six" };
  if (ball.runsOffBat === 4) return { label: "4", cls: "four" };
  return { label: String(ball.totalRuns), cls: "" };
}

export function Scoreboard({
  match,
  recentBalls,
  connectionState,
  user,
  onOpenAuth,
  onLogout,
  onSimulateBall,
  simulating,
}: ScoreboardProps) {
  const statusLabel =
    connectionState === "live"
      ? "LIVE"
      : connectionState === "reconnecting"
      ? "Reconnecting"
      : connectionState === "offline"
      ? "Offline"
      : "Connecting";

  const runsNeeded =
    match && match.currentInnings === 2 && match.targetRuns !== null
      ? Math.max(0, match.targetRuns - match.runs)
      : null;
  const ballsLeft =
    match && match.currentInnings === 2
      ? Math.max(0, match.oversPerInnings * 6 - match.legalBalls)
      : null;

  return (
    <header className="hero">
      <div className="topbar">
        <div className="brand">
          <span className="brand-dot" aria-hidden="true" />
          <span>Krikbuzz Live</span>
        </div>
        <div>
          {user ? (
            <button type="button" className="auth-btn" onClick={onLogout}>
              {user.name} · Logout
            </button>
          ) : (
            <button type="button" className="auth-btn" onClick={onOpenAuth}>
              Sign in
            </button>
          )}
        </div>
      </div>

      <div className="match-meta">
        <span>{match ? match.name : "Loading match..."}</span>
        <span className={`status-pill ${connectionState}`} role="status" aria-live="polite">
          {statusLabel}
        </span>
      </div>

      {match ? (
        <>
          <div className="score-row" aria-live="polite" aria-atomic="true">
            <div className="score-main">
              <span className="team-code">{match.battingTeam}</span>
              <span className="runs-wickets">
                {match.runs}/{match.wickets}
              </span>
              <span className="overs-text">({match.overs})</span>
            </div>
            <div className="score-stats">
              <div>
                RR <strong>{match.runRate.toFixed(2)}</strong>
              </div>
              <div>
                Inn <strong>{match.currentInnings}/2</strong> · C{match.cycle}
              </div>
            </div>
          </div>

          {runsNeeded !== null && ballsLeft !== null && (
            <div className="target-banner">
              <span>Target {match.targetRuns}</span>
              <span>
                Need {runsNeeded} off {ballsLeft} ball{ballsLeft === 1 ? "" : "s"}
              </span>
            </div>
          )}

          <div className="recent-strip" aria-label="Recent deliveries">
            {recentBalls.slice(0, 10).map((b) => {
              const badge = ballBadge(b);
              return (
                <span key={b.seq} className={`chip ${badge.cls}`} title={`Ball #${b.seq}`}>
                  {badge.label}
                </span>
              );
            })}
            {recentBalls.length === 0 && (
              <span className="overs-text">Waiting for first delivery...</span>
            )}
          </div>

          {user?.role === "admin" && (
            <div className="admin-bar">
              <button
                type="button"
                className="auth-btn"
                onClick={onSimulateBall}
                disabled={simulating}
              >
                {simulating ? "Bowling..." : "Bowl next ball (Admin)"}
              </button>
            </div>
          )}
        </>
      ) : (
        <div className="overs-text" style={{ padding: "10px 0" }}>
          Fetching live scoreboard...
        </div>
      )}
    </header>
  );
}
