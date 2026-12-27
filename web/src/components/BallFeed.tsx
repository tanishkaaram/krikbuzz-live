import type { BallView } from "../types";
import { ballBadge } from "./Scoreboard";

interface BallFeedProps {
  balls: BallView[];
  loading: boolean;
}

export function BallFeed({ balls, loading }: BallFeedProps) {
  if (loading) {
    return (
      <section className="section-box" aria-busy="true">
        <div className="empty-state">Loading commentary…</div>
      </section>
    );
  }

  if (balls.length === 0) {
    return (
      <section className="section-box">
        <div className="empty-state">No deliveries yet. Play resumes shortly.</div>
      </section>
    );
  }

  return (
    <section className="section-box" aria-label="Ball by ball commentary">
      <h2 className="section-head">
        <span>Ball-by-ball commentary</span>
        <span className="section-head-sub">Showing latest {Math.min(balls.length, 40)}</span>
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
            <article key={b.seq} className={`comm-item ${rowClass}`}>
              <div className="comm-ov-col">
                <span className="comm-ov-num">{b.overs}</span>
                <span className={`ball-dot ${badge.cls}`}>{badge.label}</span>
              </div>
              <p className="comm-copy">
                <span className="comm-lead">
                  {b.bowler} to {b.batsman}, {outcomeText}
                </span>
                {b.commentary ?? `Moved the score along.`}
                {b.commentarySource === "ai" && <span className="ai-note">ai</span>}
                <span className="comm-score-tail">
                  Innings {b.innings} · {b.scoreRuns}/{b.scoreWickets} ({b.overs} ov) · RR {b.runRate.toFixed(2)}
                </span>
              </p>
            </article>
          );
        })}
      </div>
    </section>
  );
}
