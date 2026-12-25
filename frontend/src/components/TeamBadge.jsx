import { teamLogoSrc, teamMonogram } from "@/lib/utils";

/**
 * Renders the team's local crest image when available (Mumbai Mavericks, Bengaluru Blazers),
 * falling back cleanly to an uppercase monogram badge for other teams.
 *
 * @param {{
 *   name: string,
 *   size?: "xs"|"sm"|"md"|"lg",
 *   alt?: string,
 *   className?: string
 * }} props
 */
export default function TeamBadge({ name, size = "md", alt = "", className = "" }) {
  const logoSrc = teamLogoSrc(name);

  const dims = {
    xs: "h-5 w-[30px] rounded-md",
    sm: "h-7 w-[42px] rounded-lg",
    md: "h-9 w-[54px] rounded-xl",
    lg: "h-11 w-[66px] rounded-xl sm:h-12 sm:w-[72px]"
  }[size] || "h-9 w-[54px] rounded-xl";

  if (logoSrc) {
    const isDarkLogo = logoSrc.endsWith(".jpg");
    return (
      <span
        style={{ backgroundColor: isDarkLogo ? "#000000" : "#FFFFFF" }}
        className={`inline-flex shrink-0 items-center justify-center overflow-hidden border border-[var(--border)] p-0.5 ${dims} ${className}`}
      >
        <img
          src={logoSrc}
          alt={alt || name}
          className="h-full w-full object-contain"
        />
      </span>
    );
  }

  return (
    <span
      aria-hidden="true"
      className={`inline-flex shrink-0 items-center justify-center bg-[var(--primary-soft)] font-mono text-[10px] font-bold text-[var(--primary-text)] ring-1 ring-[var(--primary-border)] ${dims} ${className}`}
    >
      {teamMonogram(name)}
    </span>
  );
}
