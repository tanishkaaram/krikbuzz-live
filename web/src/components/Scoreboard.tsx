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
  alertsEnabled: boolean;
  onToggleAlerts: () => void;
}

export function ballBadge(ball: BallView): { label: string; cls: string } {
  if (ball.wicket) return { label: "W", cls: "wicket" };
  if (ball.extraType === "wide") return { label: "wd", cls: "extra" };
  if (ball.extraType === "no_ball") return { label: "nb", cls: "extra" };
  if (ball.runsOffBat === 6) return { label: "6", cls: "six" };
  if (ball.runsOffBat === 4) return { label: "4", cls: "four" };
  if (ball.totalRuns === 0) return { label: "•", cls: "" };
  return { label: String(ball.totalRuns), cls: "" };
}

function teamFlagClass(code: string): string {
  const normalized = code.toLowerCase();
  if (normalized.startsWith("ind")) return "ind";
  if (normalized.startsWith("aus")) return "aus";
  return "ind";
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
  alertsEnabled,
  onToggleAlerts,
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

  const firstInnTarget = match && match.targetRuns !== null ? match.targetRuns - 1 : null;

  return (
    <>
      <header className="site-nav">
        <div className="container site-nav-inner">
          <div className="nav-left">
            <div className="wordmark">
              <span>krikbuzz</span>
              <span className="wordmark-tag">Live</span>
            </div>
            {match && (
              <div className="nav-ticker">
                <span>
                  {match.teamA} vs {match.teamB}
                </span>
                <strong>
                  {match.battingTeam} {match.runs}/{match.wickets} ({match.overs})
                </strong>
              </div>
            )}
          </div>
          {user ? (
            <button type="button" className="nav-user-btn" onClick={onLogout}>
              {user.name} · Sign out
            </button>
          ) : (
            <button type="button" className="nav-user-btn" onClick={onOpenAuth}>
              Sign in
            </button>
          )}
        </div>
      </header>

      <section className="masthead" aria-label="Live scoreboard">
        <div className="container masthead-inner">
          <div className="breadcrumb-row">
            <span className="crumb-text">
              Live Scores / {match ? `${match.teamA} vs ${match.teamB}` : "Match Centre"}
            </span>
            <span className={`status-badge ${connectionState}`} role="status" aria-live="polite">
              <span className="status-dot" aria-hidden="true" />
              {statusLabel}
            </span>
          </div>

          <h1 className="match-heading">
            {match ? match.name : "Loading live match…"}
          </h1>

          {match ? (
            <>
              <div className="scoreboard-grid" aria-live="polite" aria-atomic="true">
                <div className="teams-block">
                  {/* Team A row */}
                  <div className="team-score-row">
                    <div className="team-identity">
                      <span className={`flag-mark ${teamFlagClass(match.teamA)}`} aria-hidden="true" />
                      <span className={`team-name ${match.currentInnings === 1 ? "" : "waiting"}`}>
                        {match.teamA}
                      </span>
                    </div>
                    <div className="team-digits">
                      {match.currentInnings === 1 ? (
                        <>
                          <span className="big-runs">
                            {match.runs}/{match.wickets}
                          </span>
                          <span className="overs-note">({match.overs} ov)</span>
                        </>
                      ) : (
                        <span className="overs-note">
                          <strong>{firstInnTarget ?? "-"}</strong> ({match.oversPerInnings} ov)
                        </span>
                      )}
                    </div>
                  </div>

                  {/* Team B row */}
                  <div className="team-score-row">
                    <div className="team-identity">
                      <span className={`flag-mark ${teamFlagClass(match.teamB)}`} aria-hidden="true" />
                      <span className={`team-name ${match.currentInnings === 2 ? "" : "waiting"}`}>
                        {match.teamB}
                      </span>
                    </div>
                    <div className="team-digits">
                      {match.currentInnings === 2 ? (
                        <>
                          <span className="big-runs">
                            {match.runs}/{match.wickets}
                          </span>
                          <span className="overs-note">({match.overs} ov)</span>
                        </>
                      ) : (
                        <span className="yet-to-bat">Yet to bat</span>
                      )}
                    </div>
                  </div>
                </div>

                <div className="meta-strip">
                  <span>
                    CRR <strong>{match.runRate.toFixed(2)}</strong>
                  </span>
                  <span>
                    Innings <strong>{match.currentInnings} of 2</strong> · {match.oversPerInnings}-over match
                  </span>
                  <span>
                    Cycle <strong>#{match.cycle}</strong>
                  </span>
                  {runsNeeded !== null && ballsLeft !== null && (
                    <span className="target-line">
                      {match.battingTeam} need {runsNeeded} from {ballsLeft} ball{ballsLeft === 1 ? "" : "s"}
                    </span>
                  )}
                </div>
              </div>

              <div className="recent-bar">
                <div className="ball-strip" aria-label="Recent deliveries">
                  <span className="strip-label">Recent</span>
                  {recentBalls.slice(0, 10).reverse().map((b) => {
                    const badge = ballBadge(b);
                    return (
                      <span key={b.seq} className={`ball-dot ${badge.cls}`} title={`Ball ${b.overs}`}>
                        {badge.label}
                      </span>
                    );
                  })}
                  {recentBalls.length === 0 && (
                    <span className="muted">Waiting for first delivery…</span>
                  )}
                </div>

                <div className="recent-actions">
                  <button
                    type="button"
                    className={`alert-btn ${alertsEnabled ? "on" : ""}`}
                    onClick={onToggleAlerts}
                    aria-pressed={alertsEnabled}
                  >
                    {alertsEnabled ? "Wicket alerts on" : "Wicket alerts"}
                  </button>
                  {user?.role === "admin" && (
                    <button
                      type="button"
                      className="bowl-btn"
                      onClick={onSimulateBall}
                      disabled={simulating}
                    >
                      {simulating ? "Bowling…" : "+ Bowl ball"}
                    </button>
                  )}
                </div>
              </div>
            </>
          ) : (
            <div className="muted">Fetching latest score…</div>
          )}
        </div>
      </section>
    </>
  );
}
