const TOKEN_KEY = "krikbuzz_auth_token";
const USER_KEY = "krikbuzz_auth_user";

/**
 * Checks whether a JWT token string appears expired client-side.
 * Server always remains the source of truth for validation.
 * @param {string|null} token
 * @returns {boolean}
 */
function isTokenExpired(token) {
  if (!token) return true;
  try {
    const parts = token.split(".");
    if (parts.length !== 3) return true;
    const payloadJson = atob(parts[1].replace(/-/g, "+").replace(/_/g, "/"));
    const payload = JSON.parse(payloadJson);
    if (typeof payload.exp !== "number") return false;
    return Date.now() >= payload.exp * 1000;
  } catch {
    return true;
  }
}

/**
 * Reads saved auth state from localStorage safely in browser contexts.
 * @returns {{token: string|null, user: import("./types").UserDto|null}}
 */
export function loadAuth() {
  if (typeof window === "undefined") return { token: null, user: null };
  try {
    const token = window.localStorage.getItem(TOKEN_KEY);
    const rawUser = window.localStorage.getItem(USER_KEY);
    if (!token || isTokenExpired(token)) {
      clearAuth();
      return { token: null, user: null };
    }
    const user = rawUser ? JSON.parse(rawUser) : null;
    return { token, user };
  } catch {
    return { token: null, user: null };
  }
}

/**
 * Saves auth token and public user profile to localStorage.
 * @param {string} token
 * @param {import("./types").UserDto} user
 */
export function saveAuth(token, user) {
  if (typeof window === "undefined") return;
  try {
    window.localStorage.setItem(TOKEN_KEY, token);
    window.localStorage.setItem(USER_KEY, JSON.stringify(user));
    window.dispatchEvent(new Event("krikbuzz-auth-change"));
  } catch {
    // Ignore storage quota errors in restricted browsing modes.
  }
}

/**
 * Clears auth token and user profile from localStorage.
 */
export function clearAuth() {
  if (typeof window === "undefined") return;
  try {
    window.localStorage.removeItem(TOKEN_KEY);
    window.localStorage.removeItem(USER_KEY);
    window.dispatchEvent(new Event("krikbuzz-auth-change"));
  } catch {
    // Ignore storage errors.
  }
}
