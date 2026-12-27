import { useState, type FormEvent } from "react";
import { api, ApiError } from "../api/client";
import type { AskResponse } from "../types";

interface AskMatchProps {
  matchId: string;
}

const SUGGESTIONS = ["Top scorer?", "Best bowler?", "Run rate?", "Extras?"];

export function AskMatch({ matchId }: AskMatchProps) {
  const [question, setQuestion] = useState("");
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [result, setResult] = useState<AskResponse | null>(null);

  async function submitQuestion(q: string) {
    const trimmed = q.trim();
    if (!trimmed) return;
    setQuestion(trimmed);
    setLoading(true);
    setError(null);
    try {
      const res = await api.ask(matchId, trimmed);
      setResult(res);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not load answer.");
    } finally {
      setLoading(false);
    }
  }

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    submitQuestion(question);
  }

  return (
    <section className="section-box" aria-label="Ask about this match">
      <h2 className="section-head">
        <span>Ask the match</span>
        <span className="section-head-sub">Match stats</span>
      </h2>
      <div className="section-body">
        <div className="suggest-list">
          {SUGGESTIONS.map((s) => (
            <button
              key={s}
              type="button"
              className="suggest-btn"
              onClick={() => submitQuestion(s)}
              disabled={loading}
            >
              {s}
            </button>
          ))}
        </div>

        <form className="inline-form" onSubmit={handleSubmit}>
          <input
            className="text-input"
            type="text"
            maxLength={300}
            value={question}
            onChange={(e) => setQuestion(e.target.value)}
            placeholder="Ask about score, wickets, bowlers…"
            aria-label="Ask a question about the live match"
          />
          <button type="submit" className="btn-primary" disabled={loading || !question.trim()}>
            {loading ? "…" : "Ask"}
          </button>
        </form>

        {error && (
          <div className="notice error" role="alert" style={{ marginTop: 10, border: "1px solid var(--line)" }}>
            {error}
          </div>
        )}

        {result && (
          <div
            className={`answer-box ${result.queryType === "UNSUPPORTED" ? "refusal" : ""}`}
            role="status"
            aria-live="polite"
          >
            {result.answer}
          </div>
        )}
      </div>
    </section>
  );
}
