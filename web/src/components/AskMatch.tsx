import { useState, type FormEvent } from "react";
import { api, ApiError } from "../api/client";
import type { AskResponse } from "../types";

interface AskMatchProps {
  matchId: string;
}

const SUGGESTIONS = ["Top scorer?", "Best bowler?", "Run rate?", "Extras?"];

interface SpeechRecognitionLike {
  lang: string;
  interimResults: boolean;
  maxAlternatives: number;
  onresult: ((ev: { results: ArrayLike<ArrayLike<{ transcript: string }>> }) => void) | null;
  onerror: (() => void) | null;
  onend: (() => void) | null;
  start: () => void;
}

function getSpeechConstructor(): (new () => SpeechRecognitionLike) | null {
  const w = window as unknown as {
    SpeechRecognition?: new () => SpeechRecognitionLike;
    webkitSpeechRecognition?: new () => SpeechRecognitionLike;
  };
  return w.SpeechRecognition ?? w.webkitSpeechRecognition ?? null;
}

export function AskMatch({ matchId }: AskMatchProps) {
  const [question, setQuestion] = useState("");
  const [loading, setLoading] = useState(false);
  const [listening, setListening] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [result, setResult] = useState<AskResponse | null>(null);

  const voiceSupported = typeof window !== "undefined" && getSpeechConstructor() !== null;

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

  function handleVoice() {
    const Ctor = getSpeechConstructor();
    if (!Ctor || listening) return;
    setError(null);
    const recognition = new Ctor();
    recognition.lang = "en-IN";
    recognition.interimResults = false;
    recognition.maxAlternatives = 1;
    setListening(true);

    recognition.onresult = (ev) => {
      const transcript = ev.results[0]?.[0]?.transcript ?? "";
      if (transcript.trim()) {
        void submitQuestion(transcript);
      }
    };
    recognition.onerror = () => {
      setError("Could not capture voice input. Try typing instead.");
      setListening(false);
    };
    recognition.onend = () => {
      setListening(false);
    };
    recognition.start();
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
          {voiceSupported && (
            <button
              type="button"
              className={`voice-btn ${listening ? "listening" : ""}`}
              onClick={handleVoice}
              disabled={loading}
              aria-label={listening ? "Listening for question" : "Ask by voice"}
              title={listening ? "Listening…" : "Ask by voice"}
            >
              {listening ? "…" : "Mic"}
            </button>
          )}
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
