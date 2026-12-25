"use client";

import { useEffect, useState } from "react";
import { Moon, Sun } from "lucide-react";
import { applyTheme, useTheme } from "@/lib/theme";

/**
 * Accessible header button to switch between light and dark themes.
 * Persists user choice in localStorage and avoids hydration mismatch.
 */
export default function ThemeToggle() {
  const theme = useTheme();
  const [mounted, setMounted] = useState(false);

  useEffect(() => {
    setMounted(true);
  }, []);

  const isDark = theme === "dark";
  const label = isDark ? "Switch to light theme" : "Switch to dark theme";

  function handleToggle() {
    applyTheme(isDark ? "light" : "dark", true);
  }

  return (
    <button
      type="button"
      onClick={handleToggle}
      aria-label={mounted ? label : "Toggle color theme"}
      title={mounted ? label : "Toggle color theme"}
      className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-lg border border-[var(--border)] bg-[var(--surface)] text-[var(--muted)] transition hover:border-[var(--primary-border)] hover:text-[var(--text)]"
    >
      {mounted ? (
        isDark ? (
          <Sun className="h-4 w-4" aria-hidden="true" />
        ) : (
          <Moon className="h-4 w-4" aria-hidden="true" />
        )
      ) : (
        <span className="h-4 w-4" aria-hidden="true" />
      )}
    </button>
  );
}
