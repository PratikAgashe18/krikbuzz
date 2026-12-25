import { clsx } from "clsx";
import { twMerge } from "tailwind-merge";

/**
 * Combines conditional Tailwind class names cleanly.
 * @param {...any} inputs
 * @returns {string}
 */
export function cn(...inputs) {
  return twMerge(clsx(inputs));
}

/**
 * Formats legal ball count into standard cricket overs notation (e.g. 14 -> "2.2").
 * @param {number} legalBalls
 * @returns {string}
 */
export function formatOvers(legalBalls) {
  const safe = Math.max(0, Number(legalBalls) || 0);
  return `${Math.floor(safe / 6)}.${safe % 6}`;
}

/**
 * Formats a UTC ISO timestamp into India Standard Time (Asia/Kolkata).
 * Prefers server-formatted IST string when already provided.
 * @param {string|null|undefined} utcIso
 * @param {string|null|undefined} [fallbackIst]
 * @returns {string}
 */
export function formatIstTime(utcIso, fallbackIst = null) {
  if (fallbackIst && typeof fallbackIst === "string" && fallbackIst.trim()) {
    return fallbackIst.trim();
  }
  if (!utcIso) return "Time TBA";
  try {
    const date = new Date(utcIso);
    if (Number.isNaN(date.getTime())) return "Time TBA";
    const formatted = new Intl.DateTimeFormat("en-IN", {
      timeZone: "Asia/Kolkata",
      day: "numeric",
      month: "short",
      year: "numeric",
      hour: "numeric",
      minute: "2-digit",
      hour12: true
    })
      .format(date)
      .replace(/\b(am|pm)\b/gi, (m) => m.toUpperCase());
    return `${formatted} IST`;
  } catch {
    return "Time TBA";
  }
}

/**
 * Formats a clock-only timestamp in IST (e.g. for "Updated 11:45 AM IST").
 * @param {string|null|undefined} utcIso
 * @returns {string}
 */
export function formatIstClock(utcIso) {
  if (!utcIso) return "";
  try {
    const date = new Date(utcIso);
    if (Number.isNaN(date.getTime())) return "";
    const formatted = new Intl.DateTimeFormat("en-IN", {
      timeZone: "Asia/Kolkata",
      hour: "numeric",
      minute: "2-digit",
      hour12: true
    })
      .format(date)
      .replace(/\b(am|pm)\b/gi, (m) => m.toUpperCase());
    return `${formatted} IST`;
  } catch {
    return "";
  }
}

/**
 * Extracts up to 2 team names from an external match object without inventing names.
 * @param {{teams?: string[], name?: string}} match
 * @returns {string[]}
 */
export function extractTeams(match) {
  if (Array.isArray(match?.teams) && match.teams.filter(Boolean).length >= 2) {
    return match.teams.filter(Boolean).slice(0, 2);
  }
  const rawName = String(match?.name || "").trim();
  if (!rawName) return [];
  const headline = rawName.split(",")[0] || rawName;
  const parts = headline.split(/\s+vs\s+|\s+v\s+/i).map((p) => p.trim()).filter(Boolean);
  if (parts.length >= 2) {
    return parts.slice(0, 2);
  }
  return Array.isArray(match?.teams) ? match.teams.filter(Boolean) : [];
}

/**
 * Returns the local static logo path for known demo teams, or null when unavailable.
 * @param {string} name
 * @returns {string|null}
 */
export function teamLogoSrc(name) {
  const key = String(name || "").trim().toLowerCase();
  if (key === "mumbai mavericks") return "/mumbai-mavericks.png";
  if (key === "bengaluru blazers") return "/bengaluru-blazers.jpg";
  return null;
}

/**
 * Builds a short uppercase monogram (2–3 letters) from a team name.
 * @param {string} name
 * @returns {string}
 */
export function teamMonogram(name) {
  const clean = String(name || "")
    .replace(/[^a-zA-Z0-9\s]/g, " ")
    .trim();
  if (!clean) return "TM";
  const words = clean.split(/\s+/).filter(Boolean);
  if (words.length >= 2) {
    return words
      .slice(0, 3)
      .map((w) => w[0])
      .join("")
      .toUpperCase();
  }
  return words[0].slice(0, 3).toUpperCase();
}
