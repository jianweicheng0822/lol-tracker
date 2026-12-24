/**
 * @file api.ts
 * @description Centralized HTTP client for all backend API calls including authentication,
 *   Riot API data fetching, favorites management, trend endpoints, and AI match analysis streaming.
 * @module frontend.api
 */
import { getVisitorId } from "./utils/visitor";
import type { Roast } from "./utils/roast";

/**
 * Base URL for API requests. In development the browser calls the backend on
 * localhost:8080 directly (cross-origin, so the backend's CORS_ORIGIN must allow
 * the Vite origin); in production the React build is served by Spring Boot on the same origin.
 */
const BASE = import.meta.env.DEV ? "http://localhost:8080" : "";

export const TOKEN_KEY = "lol_tracker_jwt";

/** Fired on window whenever the stored token changes (login, logout, OAuth), so UI can update. */
export const AUTH_CHANGE_EVENT = "lol-tracker:auth-change";

/**
 * Fired on window when a response used older Riot data because Riot couldn't be asked right now.
 * `detail` is the epoch ms when that data was fetched (from the X-Data-Stale-Since header).
 */
export const STALE_DATA_EVENT = "lol-tracker:stale-data";

const DEFAULT_TIMEOUT_MS = 15_000;

function fetchWithTimeout(url: string, opts?: RequestInit, timeoutMs = DEFAULT_TIMEOUT_MS): Promise<Response> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  return fetch(url, { ...opts, signal: controller.signal })
    .then((res) => {
      // The server rejected the token we sent (expired or invalid): stop showing the user as logged in
      const sentToken = new Headers(opts?.headers).has("Authorization");
      if (res.status === 401 && sentToken && getAuthToken()) setAuthToken(null);
      const staleSince = Number(res.headers?.get("X-Data-Stale-Since"));
      if (staleSince > 0) window.dispatchEvent(new CustomEvent(STALE_DATA_EVENT, { detail: staleSince }));
      return res;
    })
    .finally(() => clearTimeout(timer));
}

/**
 * Persist or clear the JWT authentication token in local storage.
 *
 * @param token - The JWT string to store, or null to remove the token.
 */
export function setAuthToken(token: string | null) {
  if (token) {
    localStorage.setItem(TOKEN_KEY, token);
  } else {
    localStorage.removeItem(TOKEN_KEY);
  }
  window.dispatchEvent(new Event(AUTH_CHANGE_EVENT));
}

/**
 * Retrieve the stored JWT authentication token.
 *
 * @returns The JWT string if present, otherwise null.
 */
export function getAuthToken(): string | null {
  return localStorage.getItem(TOKEN_KEY);
}

/**
 * Read the username (the JWT "sub" claim) from a token, for display only. The token isn't
 * verified here; the backend does that on every request.
 *
 * @returns The username, or null if the token can't be read.
 */
export function usernameFromToken(token: string): string | null {
  const sub = tokenClaims(token)?.sub;
  return typeof sub === "string" && sub ? sub : null;
}

/**
 * Whether a token can still be used: it has a readable payload and, if it carries an expiry
 * ("exp", seconds), that time hasn't passed. Not a signature check; the backend does that.
 */
export function isTokenUsable(token: string, nowMs: number): boolean {
  const claims = tokenClaims(token);
  if (!claims) return false;
  return typeof claims.exp !== "number" || claims.exp * 1000 > nowMs;
}

function tokenClaims(token: string): Record<string, unknown> | null {
  try {
    const payload = token.split(".")[1];
    if (!payload) return null;
    // base64url -> base64, then decode as UTF-8 so non-ASCII usernames survive
    const base64 = payload.replace(/-/g, "+").replace(/_/g, "/").padEnd(Math.ceil(payload.length / 4) * 4, "=");
    const json = new TextDecoder().decode(Uint8Array.from(atob(base64), (c) => c.charCodeAt(0)));
    const claims = JSON.parse(json);
    return claims && typeof claims === "object" ? claims : null;
  } catch {
    return null;
  }
}

/**
 * Build an Authorization header object from the stored JWT token.
 *
 * @returns A record containing the Bearer token header, or an empty object if unauthenticated.
 */
function authHeaders(): Record<string, string> {
  const token = getAuthToken();
  return token ? { Authorization: `Bearer ${token}` } : {};
}

/**
 * Merge default fetch options (including JWT authorization) with caller-provided overrides.
 *
 * @param extra - Additional RequestInit options to merge.
 * @returns Combined RequestInit with authorization headers applied.
 */
function fetchOpts(extra?: RequestInit): RequestInit {
  return {
    ...extra,
    headers: { ...authHeaders(), "X-Visitor-Id": getVisitorId(), ...(extra?.headers || {}) },
  };
}

/**
 * Authenticate a user and store the returned JWT token.
 *
 * @param username - The user's login name.
 * @param password - The user's password.
 * @returns The authentication response containing the JWT token.
 */
export async function login(username: string, password: string) {
  const res = await fetchWithTimeout(`${BASE}/api/auth/login`, {
    method: "POST",
    // No fetchOpts: a stale token mustn't ride along, but the visitor id should (usage metrics)
    headers: { "Content-Type": "application/json", "X-Visitor-Id": getVisitorId() },
    body: JSON.stringify({ username, password }),
  });
  if (!res.ok) throw new Error(await readErrorMessage(res));
  const data = await res.json();
  setAuthToken(data.token);
  return data;
}

/**
 * Register a new user account and store the returned JWT token.
 *
 * @param username - The desired login name.
 * @param password - The desired password.
 * @returns The registration response containing the JWT token.
 */
export async function register(username: string, password: string) {
  const res = await fetchWithTimeout(`${BASE}/api/auth/register`, {
    method: "POST",
    // No fetchOpts: a stale token mustn't ride along, but the visitor id should (usage metrics)
    headers: { "Content-Type": "application/json", "X-Visitor-Id": getVisitorId() },
    body: JSON.stringify({ username, password }),
  });
  if (!res.ok) throw new Error(await readErrorMessage(res));
  const data = await res.json();
  setAuthToken(data.token);
  return data;
}

/**
 * Extract a human-readable error message from a failed HTTP response.
 *
 * @param res - The failed Response object.
 * @returns A descriptive error string parsed from the response body.
 */
export async function readErrorMessage(res: Response): Promise<string> {
  try {
    const type = res.headers.get("content-type") || "";
    if (type.includes("application/json")) {
      const body = await res.json();
      return body?.message || body?.error || statusMessage(res.status);
    }
    const text = (await res.text()).trim();
    // Proxies (nginx, Cloudflare) answer with an HTML error page while the backend is down or
    // restarting; that markup means nothing to a user, so only short plain text is shown as-is
    const isHtml = type.includes("text/html") || text.startsWith("<");
    return text && !isHtml && text.length <= 200 ? text : statusMessage(res.status);
  } catch {
    return "An unknown network error occurred.";
  }
}

/** A plain-language message for an HTTP error status, for when the body has nothing usable. */
function statusMessage(status: number): string {
  if (status === 429) return "Too many requests. Please wait a moment and try again.";
  if (status === 502 || status === 503 || status === 504) {
    return "The server is temporarily unavailable. Please try again in a moment.";
  }
  if (status >= 500) return "Something went wrong on our side. Please try again.";
  return `Request failed (error ${status}).`;
}

/** Thrown when the requested player doesn't exist in that region (HTTP 404). */
export class PlayerNotFoundError extends Error {
  constructor(message = "Player not found") {
    super(message);
    this.name = "PlayerNotFoundError";
  }
}

/**
 * Fetch a summoner account by Riot ID (game name + tag) and region.
 *
 * @param gameName - The summoner's game name portion of their Riot ID.
 * @param tag - The tag portion of the Riot ID (e.g., "NA1").
 * @param region - The Riot API region code (e.g., "NA", "EUW").
 * @returns The resolved account object including PUUID and profile icon.
 * @throws PlayerNotFoundError if no such Riot ID exists in that region.
 */
export async function fetchAccount(gameName: string, tag: string, region: string) {
  const res = await fetchWithTimeout(
    `${BASE}/api/summoner?gameName=${encodeURIComponent(gameName)}&tag=${encodeURIComponent(tag)}&region=${region}`,
    fetchOpts()
  );
  if (res.status === 404) throw new PlayerNotFoundError(await readErrorMessage(res));
  if (!res.ok) throw new Error(await readErrorMessage(res));
  return res.json();
}

/**
 * Fetch a summoner account by PUUID and region.
 *
 * @param puuid - The player's PUUID.
 * @param region - The Riot API region code.
 * @returns The resolved account object including current gameName/tagLine and profile icon.
 */
export async function fetchAccountByPuuid(puuid: string, region: string) {
  const res = await fetchWithTimeout(
    `${BASE}/api/summoner/by-puuid?puuid=${encodeURIComponent(puuid)}&region=${region}`,
    fetchOpts()
  );
  if (res.status === 404) throw new PlayerNotFoundError(await readErrorMessage(res));
  if (!res.ok) throw new Error(await readErrorMessage(res));
  return res.json();
}

/**
 * Fetch paginated match summaries for a player.
 *
 * @param puuid - The player's PUUID from the Riot API.
 * @param region - The Riot API region code.
 * @param count - Number of matches to retrieve per page.
 * @param start - The offset index for pagination (e.g., 0, 10, 20...).
 * @param queue - Optional Riot queue ID to filter by (e.g. 420 for ranked solo).
 * @returns An array of match summary objects.
 */
export async function fetchMatchSummaries(puuid: string, region: string, count = 10, start = 0, queue?: number) {
  const queueParam = queue != null ? `&queue=${queue}` : "";
  const res = await fetchWithTimeout(
    `${BASE}/api/matches/summary?puuid=${encodeURIComponent(puuid)}&region=${region}&count=${count}&start=${start}${queueParam}`,
    fetchOpts(),
    30_000
  );
  if (!res.ok) throw new Error(await readErrorMessage(res));
  return res.json();
}

/**
 * Fetch aggregated player statistics over recent matches.
 *
 * @param puuid - The player's PUUID.
 * @param region - The Riot API region code.
 * @param count - Number of recent matches to include in the aggregation.
 * @returns Aggregated stats including win rate, average KDA, etc.
 */
export async function fetchStats(puuid: string, region: string, count = 10) {
  const res = await fetchWithTimeout(
    `${BASE}/api/stats?puuid=${encodeURIComponent(puuid)}&region=${region}&count=${count}`,
    fetchOpts(),
    30_000
  );
  if (!res.ok) throw new Error(await readErrorMessage(res));
  return res.json();
}

/**
 * Fetch ranked queue entries (Solo/Duo, Flex) for a player.
 *
 * @param puuid - The player's PUUID.
 * @param region - The Riot API region code.
 * @returns An array of ranked entry objects with tier, rank, and LP.
 */
export async function fetchRanked(puuid: string, region: string) {
  const res = await fetchWithTimeout(
    `${BASE}/api/ranked?puuid=${encodeURIComponent(puuid)}&region=${region}`,
    fetchOpts()
  );
  if (!res.ok) throw new Error(await readErrorMessage(res));
  return res.json();
}

/**
 * Fetch the full match detail including all participants and team objectives.
 *
 * @param matchId - The unique Riot match identifier (e.g., "NA1_1234567890").
 * @param region - The Riot API region code.
 * @returns The complete match detail with participant stats and team data.
 */
export async function fetchMatchDetail(matchId: string, region: string) {
  const res = await fetchWithTimeout(
    `${BASE}/api/matches/full-detail?matchId=${encodeURIComponent(matchId)}&region=${region}`,
    fetchOpts()
  );
  if (!res.ok) throw new Error(await readErrorMessage(res));
  return res.json();
}

/** The AI looks several things up before it answers, so this takes longer than other calls. */
const ROAST_TIMEOUT_MS = 95_000;

/**
 * Get the "Who threw?" verdict for a match, making it first if nobody has asked for it yet. Needs a login.
 *
 * @param puuid - Whose team to judge; the losing team when empty.
 */
export async function fetchRoast(matchId: string, region: string, puuid: string): Promise<Roast> {
  const params = new URLSearchParams({ matchId, region });
  if (puuid) params.set("puuid", puuid);
  const res = await fetchWithTimeout(`${BASE}/api/roast?${params}`, fetchOpts({ method: "POST" }), ROAST_TIMEOUT_MS);
  if (!res.ok) throw new Error(await readErrorMessage(res));
  return res.json();
}

/**
 * Fetch the authenticated user's list of favorite players.
 *
 * @returns An array of saved favorite player objects.
 */
export async function fetchFavorites() {
  const res = await fetchWithTimeout(`${BASE}/api/favorites`, fetchOpts());
  if (!res.ok) throw new Error(await readErrorMessage(res));
  return res.json();
}

/** Thrown when an endpoint needs a logged-in user (missing or expired token). */
export class AuthRequiredError extends Error {
  constructor(message = "Authentication required") {
    super(message);
    this.name = "AuthRequiredError";
  }
}

/**
 * Check whether a player is in the current user's favorites list.
 *
 * @param puuid - The PUUID of the player to check.
 * @returns True if the player is favorited, false otherwise.
 */
export async function checkIsFavorite(puuid: string): Promise<boolean> {
  const res = await fetchWithTimeout(`${BASE}/api/favorites/check/${puuid}`, fetchOpts());
  if (!res.ok) return false;
  const data = await res.json();
  return data.isFavorite;
}

/**
 * Add a player to the authenticated user's favorites list.
 *
 * @param puuid - The player's PUUID.
 * @param gameName - The player's game name.
 * @param tagLine - The player's Riot ID tag.
 * @param region - The Riot API region code.
 * @returns The created favorite entry.
 */
export async function addFavorite(puuid: string, gameName: string, tagLine: string, region: string) {
  const res = await fetchWithTimeout(`${BASE}/api/favorites`, fetchOpts({
    method: "POST",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify({ puuid, gameName, tagLine, region }),
  }));
  if (res.status === 401) throw new AuthRequiredError(await readErrorMessage(res));
  // Already saved (another tab, or a second click): that's what the caller wanted
  if (res.status === 409) return null;
  if (!res.ok) throw new Error(await readErrorMessage(res));
  return res.json();
}

/**
 * Remove a player from the authenticated user's favorites list.
 *
 * @param puuid - The PUUID of the player to remove.
 */
export async function removeFavorite(puuid: string) {
  const res = await fetchWithTimeout(`${BASE}/api/favorites/${puuid}`, fetchOpts({ method: "DELETE" }));
  if (res.status === 401) throw new AuthRequiredError(await readErrorMessage(res));
  if (!res.ok) throw new Error(await readErrorMessage(res));
}

/**
 * Fetch per-champion aggregated stats from the local database for the Champions tab grid.
 *
 * @param puuid - The player's PUUID.
 * @returns An array of per-champion stat objects.
 */
export async function fetchChampionStats(puuid: string, count?: number, queueId?: number) {
  const params = new URLSearchParams({ puuid });
  if (count != null) params.set("count", String(count));
  if (queueId != null) params.set("queueId", String(queueId));
  const res = await fetchWithTimeout(
    `${BASE}/api/trends/champions?${params}`,
    fetchOpts()
  );
  if (!res.ok) throw new Error(await readErrorMessage(res));
  return res.json();
}

/**
 * Fetch per-match trend data points for Performance tab charts (KDA, damage, win rate).
 *
 * @param puuid - The player's PUUID.
 * @returns An array of match trend point objects ordered chronologically.
 */
export async function fetchMatchTrends(puuid: string) {
  const res = await fetchWithTimeout(
    `${BASE}/api/trends/matches?puuid=${encodeURIComponent(puuid)}`,
    fetchOpts()
  );
  if (!res.ok) throw new Error(await readErrorMessage(res));
  return res.json();
}

/**
 * Fetch LP progression history for the Performance tab LP chart.
 *
 * @param puuid - The player's PUUID.
 * @param queueType - The ranked queue type identifier (defaults to Solo/Duo).
 * @returns An array of LP snapshot objects ordered chronologically.
 */
export async function fetchLpHistory(puuid: string, queueType = "RANKED_SOLO_5x5") {
  const res = await fetchWithTimeout(
    `${BASE}/api/trends/lp?puuid=${encodeURIComponent(puuid)}&queueType=${encodeURIComponent(queueType)}`,
    fetchOpts()
  );
  if (!res.ok) throw new Error(await readErrorMessage(res));
  return res.json();
}

/**
 * Fetch the current user's subscription tier level.
 *
 * @returns An object containing the numeric tier value.
 */
export async function fetchTier(): Promise<{ tier: number }> {
  const res = await fetchWithTimeout(`${BASE}/api/tier`, fetchOpts());
  if (!res.ok) throw new Error(await readErrorMessage(res));
  return res.json();
}

/**
 * Upgrade the current user's subscription tier.
 *
 * @returns An object containing the new numeric tier value.
 */
/** Create a Stripe Checkout session and return the redirect URL. */
export async function createCheckoutSession(): Promise<{ url: string }> {
  const res = await fetchWithTimeout(`${BASE}/api/checkout/session`, { ...fetchOpts(), method: "POST" });
  if (!res.ok) throw new Error(await readErrorMessage(res));
  return res.json();
}

/** Get current subscription details (tier, status, billing info). */
export async function fetchSubscription(): Promise<{
  tier: number;
  status: string;
  currentPeriodEnd?: number;
  cancelAtPeriodEnd?: boolean;
}> {
  const res = await fetchWithTimeout(`${BASE}/api/subscription`, fetchOpts());
  if (!res.ok) throw new Error(await readErrorMessage(res));
  return res.json();
}

/** Cancel subscription at end of current billing period. */
export async function cancelSubscription(): Promise<{ cancelAtPeriodEnd: boolean }> {
  const res = await fetchWithTimeout(`${BASE}/api/subscription/cancel`, { ...fetchOpts(), method: "POST" });
  if (!res.ok) throw new Error(await readErrorMessage(res));
  return res.json();
}

/** Open Stripe Customer Portal for billing management. */
export async function createPortalSession(): Promise<{ url: string }> {
  const res = await fetchWithTimeout(`${BASE}/api/checkout/portal`, { ...fetchOpts(), method: "POST" });
  if (!res.ok) throw new Error(await readErrorMessage(res));
  return res.json();
}

/**
 * Fetch the ranked leaderboard for a given tier, queue, and region.
 *
 * @param region - The Riot API region code (e.g., "NA", "KR").
 * @param queue - The ranked queue identifier (e.g., "RANKED_SOLO_5x5").
 * @param tier - The apex tier: "challenger", "grandmaster", or "master".
 * @returns An array of leaderboard entries sorted by LP descending.
 */
export async function fetchMultiSearch(players: string[], region: string) {
  const res = await fetchWithTimeout(`${BASE}/api/multi-search`, fetchOpts({
    method: "POST",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify({ players, region }),
  }));
  if (!res.ok) throw new Error(await readErrorMessage(res));
  return res.json();
}

/**
 * Marks a request the page makes by itself (the home page's leaderboard preview, the live-game
 * check when a player page opens), so usage analytics don't count it as someone using the feature.
 */
const AUTO_LOAD: RequestInit = { headers: { "X-Auto-Load": "1" } };

export async function fetchLiveGame(puuid: string, region: string, auto = false) {
  const res = await fetchWithTimeout(
    `${BASE}/api/live-game?puuid=${encodeURIComponent(puuid)}&region=${region}`,
    fetchOpts(auto ? AUTO_LOAD : undefined)
  );
  // 204: not in a game (older backends answered 404)
  if (res.status === 204 || res.status === 404) return null;
  if (!res.ok) throw new Error(await readErrorMessage(res));
  return res.json();
}

export async function fetchLeaderboard(region: string, queue: string, tier: string, page = 0, size = 50, auto = false) {
  const res = await fetchWithTimeout(
    `${BASE}/api/leaderboard?region=${encodeURIComponent(region)}&queue=${encodeURIComponent(queue)}&tier=${encodeURIComponent(tier)}&page=${page}&size=${size}`,
    fetchOpts(auto ? AUTO_LOAD : undefined)
  );
  if (!res.ok) throw new Error(await readErrorMessage(res));
  return res.json();
}

// --- OAuth2 ---

export function getOAuthUrl(provider: "google" | "discord"): string {
  return `${BASE}/api/oauth2/${provider}/authorize`;
}

export async function fetchOAuthProviders(): Promise<{ google: boolean; discord: boolean }> {
  const res = await fetchWithTimeout(`${BASE}/api/oauth2/providers`);
  if (!res.ok) return { google: false, discord: false };
  return res.json();
}

export type OAuthProvider = "google" | "discord";

/** How the logged-in user can sign in: a password, and which providers are linked. */
export async function fetchLinkedAccounts(): Promise<{ hasPassword: boolean; linked: OAuthProvider[] }> {
  const res = await fetchWithTimeout(`${BASE}/api/oauth2/accounts`, fetchOpts({ headers: authHeaders() }));
  if (res.status === 401) throw new AuthRequiredError(await readErrorMessage(res));
  if (!res.ok) throw new Error(await readErrorMessage(res));
  return res.json();
}

/**
 * Start linking Google/Discord to the logged-in account. The caller sends the browser to the
 * returned URL; the provider then sends it back to /oauth-callback?linked=… (or ?link_error=…).
 */
export async function startOAuthLink(provider: OAuthProvider): Promise<string> {
  const res = await fetchWithTimeout(`${BASE}/api/oauth2/${provider}/link`, fetchOpts({
    method: "POST",
    headers: authHeaders(),
  }));
  if (res.status === 401) throw new AuthRequiredError(await readErrorMessage(res));
  if (!res.ok) throw new Error(await readErrorMessage(res));
  return (await res.json()).url;
}

/**
 * Change the logged-in user's username. Login tokens carry the username, so the server sends a new
 * token, which is saved here (everything showing the name updates).
 *
 * @returns The new username as stored (trimmed).
 * @throws Error with the server's message (e.g. "Username already taken").
 */
export async function changeUsername(username: string): Promise<string> {
  const res = await fetchWithTimeout(`${BASE}/api/auth/username`, fetchOpts({
    method: "PUT",
    headers: { ...authHeaders(), "Content-Type": "application/json" },
    body: JSON.stringify({ username }),
  }));
  if (res.status === 401) throw new AuthRequiredError(await readErrorMessage(res));
  if (!res.ok) throw new Error(await readErrorMessage(res));
  const data: { token: string; username: string } = await res.json();
  setAuthToken(data.token);
  return data.username;
}

// --- Search History ---

export async function fetchSearchHistory(): Promise<{ gameName: string; tagLine: string; region: string; searchedAt: string }[]> {
  const res = await fetchWithTimeout(`${BASE}/api/search-history`, fetchOpts());
  if (!res.ok) throw new Error(await readErrorMessage(res));
  return res.json();
}

export async function addSearchHistory(gameName: string, tagLine: string, region: string): Promise<void> {
  const res = await fetchWithTimeout(`${BASE}/api/search-history`, fetchOpts({
    method: "POST",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify({ gameName, tagLine, region }),
  }));
  if (!res.ok) throw new Error(await readErrorMessage(res));
}

export async function removeSearchHistory(gameName: string, tagLine: string, region: string): Promise<void> {
  const res = await fetchWithTimeout(`${BASE}/api/search-history`, fetchOpts({
    method: "DELETE",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify({ gameName, tagLine, region }),
  }));
  if (!res.ok) throw new Error(await readErrorMessage(res));
}

export async function clearAllSearchHistory(): Promise<void> {
  const res = await fetchWithTimeout(`${BASE}/api/search-history/all`, fetchOpts({ method: "DELETE" }));
  if (!res.ok) throw new Error(await readErrorMessage(res));
}

/**
 * Structured match data sent to the backend for AI analysis.
 * The backend constructs the LLM prompt from this data; no prompt text is sent from the frontend.
 */
export type AiMatchData = {
  champion: string;
  role: string;
  rank: string;
  kills: number;
  deaths: number;
  assists: number;
  cs: number;
  gold: number;
  damage: number;
  visionScore: number;
  gameDurationSec: number;
  win: boolean;
  items: string[];
  teamComp: string[];
  enemyComp: string[];
};

/** Single message in the AI conversation history (role: "user" or "assistant"). */
export type AiChatMessage = { role: string; content: string };

/**
 * Stream AI match analysis from the backend SSE endpoint. Read the response body
 * incrementally and invoke `onToken` for each content chunk, enabling real-time
 * rendering in the chat modal.
 *
 * @param matchData - Structured match statistics for the AI to analyze.
 * @param messages - Conversation history enabling multi-turn follow-up questions.
 * @param onToken - Callback invoked with each streamed token for incremental UI updates.
 * @returns The full accumulated AI response string.
 */
export async function analyzeMatchStream(
  matchData: AiMatchData,
  messages: AiChatMessage[],
  onToken: (token: string) => void,
): Promise<string> {
  const res = await fetch(`${BASE}/api/analyze/stream`, fetchOpts({
    method: "POST",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify({ matchData, messages }),
  }));

  if (!res.ok) throw new Error(await readErrorMessage(res));

  const reader = res.body?.getReader();
  if (!reader) throw new Error("Streaming not supported");

  const decoder = new TextDecoder();
  let full = "";
  let buffer = "";

  while (true) {
    const { done, value } = await reader.read();
    buffer += (done ? "\n\n" : decoder.decode(value, { stream: true })).replaceAll("\r", "");

    // Events end with a blank line; the last piece may still be incomplete
    const events = buffer.split("\n\n");
    buffer = events.pop() ?? "";
    for (const event of events) {
      // One space after "data:" belongs to the format; several data lines mean line breaks in the text
      const token = event
        .split("\n")
        .filter((line) => line.startsWith("data:"))
        .map((line) => line.slice(5).replace(/^ /, ""))
        .join("\n");
      if (token) {
        full += token;
        onToken(token);
      }
    }
    if (done) break;
  }

  return full;
}

// --- Feedback ---

export type FeedbackType = "bug" | "idea" | "other";

export type FeedbackEntry = {
  id: number;
  type: FeedbackType;
  message: string;
  email: string | null;
  username: string | null;
  pageUrl: string | null;
  userAgent: string | null;
  resolved: boolean;
  createdAt: string;
};

/**
 * Send the feedback form. `website` is the hidden honeypot field; people leave it empty.
 *
 * @throws Error with a readable message (validation, rate limit) when the server refuses it.
 */
export async function submitFeedback(body: {
  type: FeedbackType;
  message: string;
  email: string;
  pageUrl: string;
  website: string;
}): Promise<void> {
  const res = await fetchWithTimeout(`${BASE}/api/feedback`, fetchOpts({
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body),
  }));
  if (!res.ok) throw new Error(await readErrorMessage(res));
}

/** Thrown when the logged-in user isn't an admin (the server answers 404). */
export class NotAdminError extends Error {
  constructor() {
    super("Not found");
    this.name = "NotAdminError";
  }
}

async function adminResponse(res: Response) {
  if (res.status === 401) throw new AuthRequiredError(await readErrorMessage(res));
  if (res.status === 404) throw new NotAdminError();
  if (!res.ok) throw new Error(await readErrorMessage(res));
  return res.json();
}

/** Whether the logged-in user is an admin. Any failure counts as "no", since it only hides a link. */
export async function fetchAdminStatus(): Promise<boolean> {
  try {
    const res = await fetchWithTimeout(`${BASE}/api/admin/status`, fetchOpts());
    if (!res.ok) return false;
    const body = await res.json();
    return body?.admin === true;
  } catch {
    return false;
  }
}

/** The latest feedback, newest first. Admins only. */
export async function fetchAdminFeedback(): Promise<FeedbackEntry[]> {
  return adminResponse(await fetchWithTimeout(`${BASE}/api/admin/feedback`, fetchOpts()));
}

/** Report a page view for the usage metrics. Fire-and-forget: failures are ignored. */
export function trackPageView(page: string, referrer: string | null): void {
  sendNav({ page, referrer });
}

/**
 * Report that the visitor really interacted (scrolled, clicked, typed...). Only visitors who did
 * count in the usage metrics: scrapers loading pages in a headless browser never do.
 */
export function trackEngaged(page: string): void {
  sendNav({ page, engaged: true });
}

function sendNav(body: { page: string; referrer?: string | null; engaged?: boolean }): void {
  try {
    fetch(`${BASE}/api/nav`, fetchOpts({
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body),
      keepalive: true,
    })).catch(() => {});
  } catch {
    // Tracking must never break the page
  }
}

export type MetricsCount = { name: string; count: number; visitors: number };

export type MetricsReport = {
  zone: string;
  from: string;
  to: string;
  totals: {
    visitors: number;
    newVisitors: number;
    returningVisitors: number;
    pageViews: number;
    actions: number;
    signups: number;
    /** Ids that loaded pages but never interacted (likely automated); left out of everything else. */
    unverifiedVisitors: number;
  };
  daily: { date: string; visitors: number; newVisitors: number; pageViews: number; actions: number }[];
  features: MetricsCount[];
  pages: MetricsCount[];
  referrers: MetricsCount[];
  recent: { at: string; event: string; detail: string | null; visitor: string; username: string | null }[];
};

/** Usage over the last `days` days, today included. Admins only. */
export async function fetchAdminMetrics(days: number): Promise<MetricsReport> {
  return adminResponse(await fetchWithTimeout(`${BASE}/api/admin/usage?days=${days}`, fetchOpts()));
}

/** Mark a feedback entry handled (or not). Admins only. */
export async function setFeedbackResolved(id: number, resolved: boolean): Promise<FeedbackEntry> {
  return adminResponse(await fetchWithTimeout(`${BASE}/api/admin/feedback/${id}`, fetchOpts({
    method: "PUT",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ resolved }),
  })));
}
