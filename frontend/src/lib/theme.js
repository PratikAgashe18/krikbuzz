"use client";

import { useEffect, useState } from "react";

export const THEME_KEY = "krikbuzz-theme";
export const THEME_EVENT = "krikbuzz-theme-change";

export const THEME_META_COLOR = {
  light: "#F2F4F7",
  dark: "#0F1216"
};

/**
 * Resolves the active theme from DOM attribute, saved preference, or system setting.
 * @returns {"light"|"dark"}
 */
export function readCurrentTheme() {
  if (typeof document === "undefined") return "light";
  const attr = document.documentElement.getAttribute("data-theme");
  if (attr === "light" || attr === "dark") return attr;
  try {
    const saved = window.localStorage.getItem(THEME_KEY);
    if (saved === "light" || saved === "dark") return saved;
  } catch {
    // ignore storage errors
  }
  return window.matchMedia?.("(prefers-color-scheme: dark)").matches ? "dark" : "light";
}

/**
 * Applies the chosen theme immediately to <html> and <meta name="theme-color">.
 * @param {"light"|"dark"} theme
 * @param {boolean} persist
 */
export function applyTheme(theme, persist = true) {
  if (typeof document === "undefined") return;
  const next = theme === "dark" ? "dark" : "light";
  document.documentElement.setAttribute("data-theme", next);
  document.documentElement.classList.toggle("dark", next === "dark");
  document.documentElement.style.colorScheme = next;
  const meta = document.querySelector('meta[name="theme-color"]');
  if (meta) {
    meta.setAttribute("content", THEME_META_COLOR[next]);
  }
  if (persist) {
    try {
      window.localStorage.setItem(THEME_KEY, next);
    } catch {
      // ignore storage errors
    }
  }
  window.dispatchEvent(new CustomEvent(THEME_EVENT, { detail: next }));
}

/**
 * Subscribes to the live app theme (also reacts to system preference changes
 * when the user has not saved a manual choice).
 * @returns {"light"|"dark"}
 */
export function useTheme() {
  const [theme, setTheme] = useState("light");

  useEffect(() => {
    setTheme(readCurrentTheme());
    const onThemeChange = (e) => {
      const next = e?.detail === "dark" || e?.detail === "light" ? e.detail : readCurrentTheme();
      setTheme(next);
    };
    const onStorage = (e) => {
      if (e.key === THEME_KEY && (e.newValue === "light" || e.newValue === "dark")) {
        applyTheme(e.newValue, false);
        setTheme(e.newValue);
      }
    };
    const mq = window.matchMedia?.("(prefers-color-scheme: dark)");
    const onSystemChange = (e) => {
      try {
        const saved = window.localStorage.getItem(THEME_KEY);
        if (saved === "light" || saved === "dark") return;
      } catch {
        // ignore storage errors
      }
      applyTheme(e.matches ? "dark" : "light", false);
    };

    window.addEventListener(THEME_EVENT, onThemeChange);
    window.addEventListener("storage", onStorage);
    mq?.addEventListener?.("change", onSystemChange);
    return () => {
      window.removeEventListener(THEME_EVENT, onThemeChange);
      window.removeEventListener("storage", onStorage);
      mq?.removeEventListener?.("change", onSystemChange);
    };
  }, []);

  return theme;
}
