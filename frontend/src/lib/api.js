import { clearAuth, loadAuth } from "./auth";

const API_BASE = (process.env.NEXT_PUBLIC_API_BASE_URL || "").replace(/\/+$/, "");

/**
 * Typed-by-JSDoc API error carrying HTTP status and backend message.
 */
export class ApiError extends Error {
  /**
   * @param {number} status
   * @param {string} message
   * @param {Record<string,string>} [fieldErrors]
   */
  constructor(status, message, fieldErrors = {}) {
    super(message);
    this.name = "ApiError";
    this.status = status;
    this.fieldErrors = fieldErrors;
  }
}

/**
 * Executes a JSON request against the backend API.
 * @param {string} path
 * @param {RequestInit & {auth?: boolean}} [options]
 * @returns {Promise<any>}
 */
export async function apiRequest(path, options = {}) {
  const { auth = false, headers = {}, ...rest } = options;
  const reqHeaders = {
    Accept: "application/json",
    ...(rest.body ? { "Content-Type": "application/json" } : {}),
    ...headers
  };

  if (auth) {
    const { token } = loadAuth();
    if (token) {
      reqHeaders.Authorization = `Bearer ${token}`;
    }
  }

  const res = await fetch(`${API_BASE}${path}`, {
    ...rest,
    headers: reqHeaders,
    cache: "no-store"
  });

  const text = await res.text();
  let data = null;
  if (text) {
    try {
      data = JSON.parse(text);
    } catch {
      data = null;
    }
  }

  if (!res.ok) {
    if (res.status === 401 && auth) {
      clearAuth();
    }
    const msg =
      (data && (data.message || data.error)) ||
      `Request failed (${res.status})`;
    throw new ApiError(res.status, msg, (data && data.fieldErrors) || {});
  }

  return data;
}

export const api = {
  /** @returns {Promise<import("./types").AuthResponse>} */
  signup: (payload) =>
    apiRequest("/api/auth/signup", { method: "POST", body: JSON.stringify(payload) }),

  /** @returns {Promise<import("./types").AuthResponse>} */
  login: (payload) =>
    apiRequest("/api/auth/login", { method: "POST", body: JSON.stringify(payload) }),

  /** @returns {Promise<{matches?: import("./types").MatchSummaryDto[]}|import("./types").MatchSummaryDto[]>} */
  getMatches: () => apiRequest("/api/matches"),

  /** @returns {Promise<{configured: boolean, updatedAt: string|null, matches: any[], live?: any[], upcoming?: any[], results?: any[], stale?: boolean, error?: string|null, cacheMinutes?: number}>} */
  getExternalMatches: () => apiRequest("/api/external/matches"),

  /** @returns {Promise<import("./types").ScorecardDto>} */
  getScorecard: (matchId) =>
    apiRequest(`/api/matches/${encodeURIComponent(matchId)}/scorecard`),

  /** @returns {Promise<import("./types").FullScorecardDto>} */
  getFullScorecard: (matchId) =>
    apiRequest(`/api/matches/${encodeURIComponent(matchId)}/full-scorecard`),

  /** @returns {Promise<{balls: import("./types").BallDto[]}>} */
  getBallsSince: (matchId, since = 0) =>
    apiRequest(`/api/matches/${encodeURIComponent(matchId)}/balls?since=${encodeURIComponent(since)}`),

  /** @returns {Promise<{entries: import("./types").LeaderboardEntryDto[]}>} */
  getLeaderboard: (matchId) =>
    apiRequest(`/api/matches/${encodeURIComponent(matchId)}/leaderboard`),

  /** @returns {Promise<{summaries: import("./types").InningsSummaryDto[]}>} */
  getSummaries: (matchId) =>
    apiRequest(`/api/matches/${encodeURIComponent(matchId)}/summaries`),

  /** @returns {Promise<{messages: import("./types").ChatMessageDto[]}>} */
  getChatHistory: (matchId, limit = 50) =>
    apiRequest(`/api/matches/${encodeURIComponent(matchId)}/chat?limit=${encodeURIComponent(limit)}`),

  /** @returns {Promise<{commentary: import("./types").CommentaryHistoryItem[]}>} */
  getCommentarySince: (matchId, since = 0, limit = 60) =>
    apiRequest(
      `/api/matches/${encodeURIComponent(matchId)}/commentary?since=${encodeURIComponent(since)}&limit=${encodeURIComponent(limit)}`
    ),

  submitPrediction: (matchId, payload) =>
    apiRequest(`/api/matches/${encodeURIComponent(matchId)}/predictions`, {
      method: "POST",
      auth: true,
      body: JSON.stringify(payload)
    }),

  postChat: (matchId, text) =>
    apiRequest(`/api/matches/${encodeURIComponent(matchId)}/chat`, {
      method: "POST",
      auth: true,
      body: JSON.stringify({ text })
    }),

  /** @returns {Promise<{answer: string}>} */
  askMatch: (matchId, question) =>
    apiRequest(`/api/matches/${encodeURIComponent(matchId)}/ask`, {
      method: "POST",
      auth: true,
      body: JSON.stringify({ question })
    })
};
