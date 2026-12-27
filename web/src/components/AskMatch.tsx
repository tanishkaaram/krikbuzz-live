import { useState, type FormEvent } from "react";
import { api, ApiError } from "../api/client";
import type { AskResponse } from "../types";

interface AskMatchProps {
  matchId: string;
}

const SUGGESTIONS = [
  "Who is the top scorer?",
  "Who is the best bowler?",
  "Current run rate?",
  "How many extras so far?",
];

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
      setError(err instanceof ApiError ? err.message : "Could not answer right now.");
    } finally {
      setLoading(false);
    }
  }

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    submitQuestion(question);
  }

  return (
    <section className="card" aria-label="Ask the match">
      <h2 className="card-title">
        <span>Ask the match</span>
        <span className="muted">Verified DB stats</span>
      </h2>
      <p className="muted" style={{ margin: "0 0 10px" }}>
        Every number is computed directly from the database. Off-topic or trick questions are refused.
      </p>

      <div className="suggest-row">
        {SUGGESTIONS.map((s) => (
          <button
            key={s}
            type="button"
            className="suggest-chip"
            onClick={() => submitQuestion(s)}
            disabled={loading}
          >
            {s}
          </button>
        ))}
      </div>

      <form className="input-row" onSubmit={handleSubmit}>
        <input
          className="text-input"
          type="text"
          maxLength={300}
          value={question}
          onChange={(e) => setQuestion(e.target.value)}
          placeholder="Ask about score, bowlers, wickets..."
          aria-label="Ask a question about the live match"
        />
        <button type="submit" className="btn-primary" disabled={loading || !question.trim()}>
          {loading ? "..." : "Ask"}
        </button>
      </form>

      {error && (
        <div className="banner error" role="alert" style={{ margin: "10px 0 0" }}>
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
    </section>
  );
}
