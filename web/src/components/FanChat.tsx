import { useEffect, useRef, useState, type FormEvent } from "react";
import { api, ApiError } from "../api/client";
import type { ChatMessageView, User } from "../types";

interface FanChatProps {
  matchId: string;
  messages: ChatMessageView[];
  token: string | null;
  user: User | null;
  loading: boolean;
  onOpenAuth: () => void;
}

function formatTime(iso: string): string {
  try {
    return new Date(iso).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" });
  } catch {
    return "";
  }
}

export function FanChat({ matchId, messages, token, user, loading, onOpenAuth }: FanChatProps) {
  const [text, setText] = useState("");
  const [sending, setSending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const listRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    if (listRef.current) {
      listRef.current.scrollTop = listRef.current.scrollHeight;
    }
  }, [messages.length]);

  async function handleSend(e: FormEvent) {
    e.preventDefault();
    if (!token || !text.trim()) return;
    setSending(true);
    setError(null);
    try {
      await api.sendChat(matchId, token, text.trim());
      setText("");
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.status === 422) {
          setError(`Message removed: ${err.message}`);
        } else if (err.status === 429) {
          setError("Please wait a moment — limit is 5 messages per 10 seconds.");
        } else {
          setError(err.message);
        }
      } else {
        setError("Could not send message.");
      }
    } finally {
      setSending(false);
    }
  }

  return (
    <section className="panel" aria-label="Fan chat">
      <h2 className="panel-header">
        <span>Fan chat</span>
        <span className="muted">Moderated</span>
      </h2>

      {loading ? (
        <div className="empty-state">Loading chat…</div>
      ) : messages.length === 0 ? (
        <div className="empty-state">No messages yet. Say hi!</div>
      ) : (
        <div className="chat-stream" ref={listRef}>
          {messages.map((m) => (
            <div key={m.id} className="chat-row">
              <span className="chat-author">{m.name}</span>
              <span>{m.text}</span>
              <span className="chat-time">{formatTime(m.createdAt)}</span>
            </div>
          ))}
        </div>
      )}

      <div className="panel-body" style={{ borderTop: "1px solid var(--line)" }}>
        {user ? (
          <form className="input-row" style={{ marginTop: 0 }} onSubmit={handleSend}>
            <input
              className="text-input"
              type="text"
              maxLength={500}
              value={text}
              onChange={(e) => setText(e.target.value)}
              placeholder="Write a comment…"
              aria-label="Chat message"
            />
            <button type="submit" className="btn-primary" disabled={sending || !text.trim()}>
              {sending ? "…" : "Post"}
            </button>
          </form>
        ) : (
          <button type="button" className="btn-primary full-width" onClick={onOpenAuth}>
            Sign in to comment
          </button>
        )}

        {error && (
          <div className="notice error" role="alert" style={{ marginTop: 10, border: "1px solid var(--line)" }}>
            {error}
          </div>
        )}
      </div>
    </section>
  );
}
