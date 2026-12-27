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
  if (ball.extraType === "wide") return { label: "Wd", cls: "extra" };
  if (ball.extraType === "no_ball") return { label: "Nb", cls: "extra" };
  if (ball.runsOffBat === 6) return { label: "6", cls: "six" };
  if (ball.runsOffBat === 4) return { label: "4", cls: "four" };
  if (ball.totalRuns === 0) return { label: "•", cls: "" };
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
      ? "Live"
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
    <>
      <header className="navbar">
        <div className="brand">
          <span>krikbuzz</span>
          <span className="brand-sub">live</span>
        </div>
        {user ? (
          <button type="button" className="nav-action" onClick={onLogout}>
            {user.name} · Sign out
          </button>
        ) : (
          <button type="button" className="nav-action" onClick={onOpenAuth}>
            Sign in
          </button>
        )}
      </header>

      <section className="score-header" aria-label="Live scoreboard">
        <div className="match-top">
          <span className="match-title">{match ? match.name : "Loading match..."}</span>
          <span className={`status-tag ${connectionState}`} role="status" aria-live="polite">
            <span className="status-dot" aria-hidden="true" />
            {statusLabel}
          </span>
        </div>

        {match ? (
          <>
            <div aria-live="polite" aria-atomic="true">
              <div className="score-main-row">
                <div className="score-primary">
                  <span className="team-label">{match.battingTeam}</span>
                  <span className="score-figure">
                    {match.runs}/{match.wickets}
                  </span>
                  <span className="overs-inline">({match.overs} ov)</span>
                </div>
              </div>
              <div className="crr-line">
                <span>
                  CRR: <strong>{match.runRate.toFixed(2)}</strong>
                </span>
                <span>
                  Innings <strong>{match.currentInnings}</strong> of 2
                </span>
                <span>
                  Cycle <strong>{match.cycle}</strong>
                </span>
              </div>
            </div>

            {runsNeeded !== null && ballsLeft !== null && (
              <div className="chase-note">
                {match.battingTeam} need {runsNeeded} run{runsNeeded === 1 ? "" : "s"} in{" "}
                {ballsLeft} ball{ballsLeft === 1 ? "" : "s"} (target {match.targetRuns})
              </div>
            )}

            <div className="recent-row">
              <div className="recent-balls" aria-label="Recent deliveries">
                <span className="recent-label">Recent:</span>
                {recentBalls.slice(0, 8).reverse().map((b) => {
                  const badge = ballBadge(b);
                  return (
                    <span key={b.seq} className={`ball-badge ${badge.cls}`} title={`Ball ${b.overs}`}>
                      {badge.label}
                    </span>
                  );
                })}
                {recentBalls.length === 0 && <span className="muted">Waiting for first ball…</span>}
              </div>

              {user?.role === "admin" && (
                <button
                  type="button"
                  className="admin-btn"
                  onClick={onSimulateBall}
                  disabled={simulating}
                >
                  {simulating ? "Bowling…" : "+ Bowl ball"}
                </button>
              )}
            </div>
          </>
        ) : (
          <div className="muted" style={{ padding: "8px 0" }}>
            Loading scoreboard…
          </div>
        )}
      </section>
    </>
  );
}
