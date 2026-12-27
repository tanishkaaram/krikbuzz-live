import type { BallView } from "../types";
import { ballBadge } from "./Scoreboard";

interface BallFeedProps {
  balls: BallView[];
  loading: boolean;
}

export function BallFeed({ balls, loading }: BallFeedProps) {
  if (loading) {
    return (
      <section className="card" aria-busy="true">
        <p className="muted" style={{ margin: 0 }}>Loading ball-by-ball feed...</p>
      </section>
    );
  }

  if (balls.length === 0) {
    return (
      <section className="card">
        <div className="empty-state">
          No deliveries yet for this match. The live simulator bowls every 2.5 seconds.
        </div>
      </section>
    );
  }

  return (
    <section className="card" aria-label="Ball by ball commentary">
      <h2 className="card-title">
        <span>Ball-by-ball</span>
        <span className="muted">Latest {Math.min(balls.length, 40)} deliveries</span>
      </h2>
      <div>
        {balls.slice(0, 40).map((b) => {
          const badge = ballBadge(b);
          const headline = b.wicket
            ? `WICKET · ${b.bowler} to ${b.batsman}`
            : b.extraType === "wide"
            ? `Wide · ${b.bowler}`
            : b.extraType === "no_ball"
            ? `No-ball · ${b.bowler} to ${b.batsman}`
            : `${b.runsOffBat} run${b.runsOffBat === 1 ? "" : "s"} · ${b.bowler} to ${b.batsman}`;

          return (
            <article key={b.seq} className="ball-item">
              <div className="ball-meta">
                <span className="ball-over">{b.overs}</span>
                <span className={`chip ${badge.cls}`}>{badge.label}</span>
              </div>
              <div className="ball-body">
                <div className="ball-headline">
                  {headline}
                  {b.commentarySource === "ai" && <span className="badge-tiny">AI</span>}
                </div>
                <div className="ball-commentary">
                  {b.commentary ?? `Score now ${b.scoreRuns}/${b.scoreWickets} (Inn ${b.innings}).`}
                </div>
              </div>
            </article>
          );
        })}
      </div>
    </section>
  );
}
