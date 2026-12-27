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
      setFeedback({
        kind: "ok",
        text: `Saved: ${selected} runs for Inn ${match.currentInnings}, Over ${targetOver}.`,
      });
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
      <section className="panel">
        <h2 className="panel-header">
          <span>{match ? `Inn ${match.currentInnings} · Over ${targetOver} poll` : "Next over poll"}</span>
          <span className="muted">10 exact / 3 close</span>
        </h2>
        <div className="panel-body">
          {!user ? (
            <div>
              <p className="muted" style={{ margin: "0 0 10px" }}>
                Sign in to lock your run prediction for the next over.
              </p>
              <button type="button" className="btn-primary" onClick={onOpenAuth}>
                Sign in to predict
              </button>
            </div>
          ) : !overAvailable ? (
            <div className="muted">
              Final over of innings {match?.currentInnings}. Predictions reopen next innings.
            </div>
          ) : (
            <>
              <div style={{ fontSize: 13, fontWeight: 500, color: "var(--ink-soft)" }}>
                How many runs in over {targetOver}?
              </div>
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
                  ? `Locked for Over ${targetOver}`
                  : submitting
                  ? "Saving…"
                  : `Lock ${selected} runs`}
              </button>
            </>
          )}

          {feedback && (
            <div
              className={`notice ${feedback.kind}`}
              role="alert"
              style={{ marginTop: 10, border: "1px solid var(--line)" }}
            >
              {feedback.text}
            </div>
          )}
        </div>
      </section>

      <section className="panel">
        <h2 className="panel-header">
          <span>Leaderboard</span>
          <span className="muted">Match standings</span>
        </h2>
        {leaderboard.length === 0 ? (
          <div className="empty-state">No scored picks yet.</div>
        ) : (
          <table className="standings-table">
            <thead>
              <tr>
                <th>#</th>
                <th>Fan</th>
                <th className="num">Overs</th>
                <th className="num">Pts</th>
              </tr>
            </thead>
            <tbody>
              {leaderboard.map((row) => (
                <tr key={row.userId}>
                  <td>{row.rank}</td>
                  <td>
                    <strong>{row.name}</strong>
                  </td>
                  <td className="num">{row.predictionsScored}</td>
                  <td className="num">
                    <strong>{row.points}</strong>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </section>

      {user && myPredictions.length > 0 && (
        <section className="panel">
          <h2 className="panel-header">Your picks</h2>
          <table className="standings-table">
            <thead>
              <tr>
                <th>Over</th>
                <th>Pick</th>
                <th className="num">Result</th>
              </tr>
            </thead>
            <tbody>
              {myPredictions.slice(0, 6).map((p) => (
                <tr key={p.id}>
                  <td>
                    C{p.cycle} · I{p.innings} Ov {p.over}
                  </td>
                  <td>
                    <strong>{p.bucket}</strong>
                  </td>
                  <td className="num">
                    {p.pointsAwarded === null ? "Pending" : `+${p.pointsAwarded}`}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </section>
      )}
    </>
  );
}
