import { useState, type FormEvent } from "react";
import { api, ApiError } from "../api/client";
import type { AuthResponse } from "../types";

interface AuthModalProps {
  onClose: () => void;
  onAuth: (auth: AuthResponse) => void;
}

export function AuthModal({ onClose, onAuth }: AuthModalProps) {
  const [mode, setMode] = useState<"login" | "signup">("login");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [name, setName] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    setSubmitting(true);
    try {
      const result =
        mode === "login"
          ? await api.login(email, password)
          : await api.signup(email, password, name);
      onAuth(result);
      onClose();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Authentication failed. Please try again.");
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="modal-backdrop" role="dialog" aria-modal="true" aria-labelledby="auth-title">
      <div className="modal">
        <div className="card-title" style={{ marginBottom: 4 }}>
          <span id="auth-title">{mode === "login" ? "Sign in to Krikbuzz" : "Create fan account"}</span>
          <button type="button" className="btn-secondary" onClick={onClose} aria-label="Close sign in dialog">
            Close
          </button>
        </div>
        <div className="switch-row" role="group" aria-label="Authentication mode">
          <button
            type="button"
            className={mode === "login" ? "btn-primary" : "btn-secondary"}
            onClick={() => { setMode("login"); setError(null); }}
          >
            Login
          </button>
          <button
            type="button"
            className={mode === "signup" ? "btn-primary" : "btn-secondary"}
            onClick={() => { setMode("signup"); setError(null); }}
          >
            Sign up
          </button>
        </div>

        <form className="form-stack" onSubmit={handleSubmit}>
          {mode === "signup" && (
            <label className="field-label">
              Name
              <input
                className="text-input"
                type="text"
                required
                minLength={1}
                maxLength={100}
                value={name}
                onChange={(e) => setName(e.target.value)}
                placeholder="Your display name"
                autoComplete="name"
              />
            </label>
          )}
          <label className="field-label">
            Email
            <input
              className="text-input"
              type="email"
              required
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              placeholder="you@example.com"
              autoComplete="email"
            />
          </label>
          <label className="field-label">
            Password
            <input
              className="text-input"
              type="password"
              required
              minLength={mode === "signup" ? 6 : 1}
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              placeholder={mode === "signup" ? "At least 6 characters" : "Password"}
              autoComplete={mode === "login" ? "current-password" : "new-password"}
            />
          </label>
          {error && (
            <div className="error-text" role="alert">
              {error}
            </div>
          )}
          <button type="submit" className="btn-primary full-width" disabled={submitting}>
            {submitting ? "Please wait..." : mode === "login" ? "Sign in" : "Create account"}
          </button>
        </form>
      </div>
    </div>
  );
}
