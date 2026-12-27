import { useState } from "react";
import { api, ApiError } from "../api/client";
import type { LeaderboardEntry, MatchView, PredictionView, User } from "../types";

interface PredictionsProps {
  match: MatchView | null;
  token: string | null;
  user: User | null;
  myPredictions: PredictionView[];
  leaderboard: LeaderboardEntry[];
  onRefresh: () => void;
  onOpenAuth: () => void;
}

const BUCKETS: Array<"0-5" | "6-10" | "11+"> = ["0-5", "6-10", "11+"];

export function Predictions({
  match,
  token,
  user,
  myPredictions,
  leaderboard,
  onRefresh,
  onOpenAuth,
}: PredictionsProps) {
  const [selected, setSelected] = useState<"0-5" | "6-10" | "11+">("6-10");
  const [submitting, setSubmitting] = useState(false);
  const [feedback, setFeedback] = useState<{ kind: "ok" | "error"; text: string } | null>(null);

  const currentOver = match ? Math.floor(match.legalBalls / 6) + 1 : 1;
  // Next over is always unlocked as long as it falls within oversPerInnings
  const targetOver = match ? Math.min(match.oversPerInnings, currentOver + 1) : 1;
  const overAvailable = match ? currentOver < match.oversPerInnings : false;
  const alreadyPredicted = Boolean(
    match &&
      myPredictions.some(
        (p) =>
          p.cycle === match.cycle &&
          p.innings === match.currentInnings &&
          p.over === targetOver
      )
  );

  async function handleSubmit() {
    if (!match || !token) return;
    setSubmitting(true);
    setFeedback(null);
    try {
      await api.predict(match.id, token, match.currentInnings, targetOver, selected);
      setFeedback({ kind: "ok", text: `Locked in ${selected} runs for Inn ${match.currentInnings} Over ${targetOver}.` });
      onRefresh();
    } catch (err) {
      setFeedback({
        kind: "error",
        text: err instanceof ApiError ? err.message : "Could not submit prediction.",
      });
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <>
      <section className="card">
        <h2 className="card-title">
          <span>Predict runs · {match ? `Inn ${match.currentInnings} Over ${targetOver}` : "Next over"}</span>
          <span className="muted">10 exact · 3 adjacent</span>
        </h2>

        {!user ? (
          <div>
            <p className="muted" style={{ margin: "0 0 10px" }}>
              Sign in to predict the next over and climb the leaderboard.
            </p>
            <button type="button" className="btn-primary" onClick={onOpenAuth}>
              Sign in to predict
            </button>
          </div>
        ) : !overAvailable ? (
          <div className="empty-state" style={{ padding: "12px 6px" }}>
            Final over of innings {match?.currentInnings} is underway. Next over opens when innings switches.
          </div>
        ) : (
          <>
            <div className="bucket-grid" role="group" aria-label="Runs bucket">
              {BUCKETS.map((b) => (
                <button
                  key={b}
                  type="button"
                  className={`bucket-btn ${selected === b ? "selected" : ""}`}
                  disabled={alreadyPredicted || submitting}
                  onClick={() => setSelected(b)}
                  aria-pressed={selected === b}
                >
                  {b}
                </button>
              ))}
            </div>
            <button
              type="button"
              className="btn-primary full-width"
              disabled={alreadyPredicted || submitting}
              onClick={handleSubmit}
            >
              {alreadyPredicted
                ? `Prediction locked for Over ${targetOver}`
                : submitting
                ? "Submitting..."
                : `Submit ${selected} for Over ${targetOver}`}
            </button>
          </>
        )}

        {feedback && (
          <div className={`banner ${feedback.kind}`} role="alert" style={{ margin: "10px 0 0" }}>
            {feedback.text}
          </div>
        )}
      </section>

      <section className="card">
        <h2 className="card-title">
          <span>Leaderboard</span>
          <span className="muted">Top fans</span>
        </h2>
        {leaderboard.length === 0 ? (
          <div className="empty-state">No scored predictions yet. Be the first!</div>
        ) : (
          <div className="row-list">
            {leaderboard.map((row) => (
              <div key={row.userId} className="list-row">
                <span>
                  <strong>#{row.rank}</strong> {row.name}
                  <span className="muted"> · {row.predictionsScored} scored</span>
                </span>
                <strong>{row.points} pts</strong>
              </div>
            ))}
          </div>
        )}
      </section>

      {user && myPredictions.length > 0 && (
        <section className="card">
          <h2 className="card-title">Your recent predictions</h2>
          <div className="row-list">
            {myPredictions.slice(0, 6).map((p) => (
              <div key={p.id} className="list-row">
                <span>
                  C{p.cycle} · Inn {p.innings} Over {p.over} · <strong>{p.bucket}</strong>
                </span>
                <span>{p.pointsAwarded === null ? "Pending" : `+${p.pointsAwarded} pts`}</span>
              </div>
            ))}
          </div>
        </section>
      )}
    </>
  );
}
