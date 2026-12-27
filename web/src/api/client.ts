import type {
  AskResponse,
  AuthResponse,
  BallView,
  ChatMessageView,
  InningsSummaryView,
  LeaderboardEntry,
  MatchView,
  PredictionView,
} from "../types";

const API_BASE = (import.meta.env.VITE_API_BASE_URL ?? "").replace(/\/$/, "");

export class ApiError extends Error {
  status: number;
  constructor(status: number, message: string) {
    super(message);
    this.status = status;
  }
}

async function request<T>(path: string, options: RequestInit = {}, token?: string | null): Promise<T> {
  const headers: Record<string, string> = {
    ...(options.body ? { "Content-Type": "application/json" } : {}),
    ...(options.headers as Record<string, string> | undefined),
  };
  if (token) {
    headers["Authorization"] = `Bearer ${token}`;
  }
  const res = await fetch(`${API_BASE}${path}`, { ...options, headers });
  if (!res.ok) {
    let msg = `Request failed (${res.status})`;
    try {
      const data = await res.json();
      if (data?.error) msg = data.error;
    } catch {
      // ignore non-JSON error body
    }
    throw new ApiError(res.status, msg);
  }
  return res.json() as Promise<T>;
}

export const api = {
  matches: () => request<MatchView[]>("/api/matches"),
  ballsSince: (matchId: string, since: number) =>
    request<{ balls: BallView[] }>(`/api/matches/${encodeURIComponent(matchId)}/balls?since=${since}`),
  signup: (email: string, password: string, name: string) =>
    request<AuthResponse>("/api/auth/signup", {
      method: "POST",
      body: JSON.stringify({ email, password, name }),
    }),
  login: (email: string, password: string) =>
    request<AuthResponse>("/api/auth/login", {
      method: "POST",
      body: JSON.stringify({ email, password }),
    }),
  predict: (matchId: string, token: string, innings: number, over: number, bucket: "0-5" | "6-10" | "11+") =>
    request<PredictionView>(
      `/api/matches/${encodeURIComponent(matchId)}/predictions`,
      { method: "POST", body: JSON.stringify({ innings, over, bucket }) },
      token
    ),
  myPredictions: (matchId: string, token: string) =>
    request<PredictionView[]>(`/api/matches/${encodeURIComponent(matchId)}/predictions/me`, {}, token),
  leaderboard: (matchId: string) =>
    request<LeaderboardEntry[]>(`/api/matches/${encodeURIComponent(matchId)}/leaderboard`),
  chatHistory: (matchId: string) =>
    request<ChatMessageView[]>(`/api/matches/${encodeURIComponent(matchId)}/chat`),
  sendChat: (matchId: string, token: string, text: string) =>
    request<ChatMessageView>(
      `/api/matches/${encodeURIComponent(matchId)}/chat`,
      { method: "POST", body: JSON.stringify({ text }) },
      token
    ),
  ask: (matchId: string, question: string) =>
    request<AskResponse>(`/api/matches/${encodeURIComponent(matchId)}/ask`, {
      method: "POST",
      body: JSON.stringify({ question }),
    }),
  summaries: (matchId: string) =>
    request<InningsSummaryView[]>(`/api/matches/${encodeURIComponent(matchId)}/summaries`),
  simulate: (matchId: string, token: string) =>
    request<BallView>(`/api/matches/${encodeURIComponent(matchId)}/simulate`, { method: "POST" }, token),
};
