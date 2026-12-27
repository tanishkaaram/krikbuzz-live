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
          setError(`Blocked by moderation: ${err.message}`);
        } else if (err.status === 429) {
          setError("Slow down — max 5 messages per 10 seconds.");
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
    <section className="card" aria-label="Fan chat">
      <h2 className="card-title">
        <span>Fan chat</span>
        <span className="muted">Moderated · 5 / 10s</span>
      </h2>

      {loading ? (
        <p className="muted">Loading chat...</p>
      ) : messages.length === 0 ? (
        <div className="empty-state">No messages yet. Kick off the conversation!</div>
      ) : (
        <div className="chat-list" ref={listRef}>
          {messages.map((m) => (
            <div key={m.id} className="chat-bubble">
              <span className="chat-name">{m.name}</span>
              <span>{m.text}</span>
            </div>
          ))}
        </div>
      )}

      {user ? (
        <form className="input-row" onSubmit={handleSend}>
          <input
            className="text-input"
            type="text"
            maxLength={500}
            value={text}
            onChange={(e) => setText(e.target.value)}
            placeholder="Say something about the match..."
            aria-label="Chat message"
          />
          <button type="submit" className="btn-primary" disabled={sending || !text.trim()}>
            {sending ? "..." : "Send"}
          </button>
        </form>
      ) : (
        <div style={{ marginTop: 12 }}>
          <button type="button" className="btn-primary full-width" onClick={onOpenAuth}>
            Sign in to join chat
          </button>
        </div>
      )}

      {error && (
        <div className="banner error" role="alert" style={{ margin: "10px 0 0" }}>
          {error}
        </div>
      )}
    </section>
  );
}
