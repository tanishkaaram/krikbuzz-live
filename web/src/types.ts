export interface User {
  id: number;
  email: string;
  name: string;
  role: "fan" | "admin";
}

export interface AuthResponse {
  token: string;
  user: User;
}

export interface MatchView {
  id: string;
  name: string;
  teamA: string;
  teamB: string;
  battingTeam: string;
  bowlingTeam: string;
  status: string;
  cycle: number;
  currentInnings: number;
  oversPerInnings: number;
  runs: number;
  wickets: number;
  legalBalls: number;
  overs: string;
  runRate: number;
  targetRuns: number | null;
  lastSeq: number;
}

export interface BallView {
  type: "ball";
  matchId: string;
  seq: number;
  cycle: number;
  innings: number;
  over: number;
  ballInOver: number;
  runsOffBat: number;
  extraRuns: number;
  totalRuns: number;
  extraType: string;
  legal: boolean;
  wicket: boolean;
  wicketType: string | null;
  batsman: string;
  bowler: string;
  scoreRuns: number;
  scoreWickets: number;
  legalBalls: number;
  overs: string;
  runRate: number;
  commentary: string | null;
  commentarySource: string;
  createdAt: string;
}

export interface PredictionView {
  id: number;
  matchId: string;
  cycle: number;
  innings: number;
  over: number;
  bucket: "0-5" | "6-10" | "11+";
  pointsAwarded: number | null;
}

export interface LeaderboardEntry {
  rank: number;
  userId: number;
  name: string;
  points: number;
  predictionsScored: number;
}

export interface ChatMessageView {
  type: "chat";
  id: number;
  matchId: string;
  userId: number;
  name: string;
  text: string;
  createdAt: string;
}

export interface AskResponse {
  answer: string;
  queryType: string;
  classifierSource: string;
}

export interface InningsSummaryView {
  type: "innings_summary";
  matchId: string;
  cycle: number;
  innings: number;
  battingTeam: string;
  bowlingTeam: string;
  totalRuns: number;
  wickets: number;
  overs: string;
  highlights: string[];
  source: string;
  createdAt: string;
}

export type ConnectionState = "connecting" | "live" | "reconnecting" | "offline";

export type WsIncoming =
  | BallView
  | ChatMessageView
  | InningsSummaryView
  | { type: "commentary"; matchId: string; seq: number; text: string; source: string }
  | { type: "leaderboard_updated"; matchId: string; cycle: number; innings: number; over: number; totalRuns: number; actualBucket: string }
  | { type: "ping"; ts: number }
  | { type: "pong"; ts: number };
