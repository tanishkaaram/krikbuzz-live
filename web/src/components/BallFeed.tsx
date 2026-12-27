import type { BallView } from "../types";
import { ballBadge } from "./Scoreboard";

interface BallFeedProps {
  balls: BallView[];
  loading: boolean;
}

export function BallFeed({ balls, loading }: BallFeedProps) {
  if (loading) {
    return (
      <section className="panel" aria-busy="true">
        <div className="empty-state">Loading commentary…</div>
      </section>
    );
  }

  if (balls.length === 0) {
    return (
      <section className="panel">
        <div className="empty-state">No deliveries yet. Play resumes shortly.</div>
      </section>
    );
  }

  return (
    <section className="panel" aria-label="Ball by ball commentary">
      <h2 className="panel-header">
        <span>Commentary</span>
        <span className="muted">Last {Math.min(balls.length, 40)} balls</span>
      </h2>
      <div>
        {balls.slice(0, 40).map((b) => {
          const badge = ballBadge(b);
          const rowClass = b.wicket
            ? "is-wicket"
            : b.runsOffBat === 6
            ? "is-six"
            : b.runsOffBat === 4
            ? "is-four"
            : "";
          const outcomeText = b.wicket
            ? "OUT!"
            : b.extraType === "wide"
            ? "wide,"
            : b.extraType === "no_ball"
            ? "no ball,"
            : b.runsOffBat === 6
            ? "SIX,"
            : b.runsOffBat === 4
            ? "FOUR,"
            : b.runsOffBat === 0
            ? "no run,"
            : `${b.runsOffBat} run${b.runsOffBat === 1 ? "" : "s"},`;

          return (
            <article key={b.seq} className={`comm-row ${rowClass}`}>
              <div className="comm-left">
                <span className="comm-over">{b.overs}</span>
                <span className={`ball-badge ${badge.cls}`}>{badge.label}</span>
              </div>
              <p className="comm-text" style={{ margin: 0 }}>
                <span className="comm-lead">
                  {b.bowler} to {b.batsman}, {outcomeText}
                </span>
                {b.commentary ?? `Score ${b.scoreRuns}/${b.scoreWickets} (Inn ${b.innings}).`}
                {b.commentarySource === "ai" && <span className="src-tag">ai</span>}
              </p>
            </article>
          );
        })}
      </div>
    </section>
  );
}
