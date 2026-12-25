/**
 * Original geometric brand mark for Krikbuzz Live: three minimal pitch stumps
 * beneath a live seam arc. Pure inline SVG — no external assets.
 * @param {{className?: string}} props
 */
export default function BrandMark({ className = "h-5 w-5" }) {
  return (
    <svg
      viewBox="0 0 24 24"
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
      className={className}
      aria-hidden="true"
    >
      <path
        d="M5 6.5C7.1 4.1 9.4 3 12 3s4.9 1.1 7 3.5"
        stroke="currentColor"
        strokeWidth="1.9"
        strokeLinecap="round"
        opacity="0.7"
      />
      <rect x="6.5" y="9" width="2.2" height="11.5" rx="1.1" fill="currentColor" />
      <rect x="10.9" y="9" width="2.2" height="11.5" rx="1.1" fill="currentColor" />
      <rect x="15.3" y="9" width="2.2" height="11.5" rx="1.1" fill="currentColor" />
      <rect x="6" y="7.8" width="12" height="1.5" rx="0.75" fill="var(--live)" />
    </svg>
  );
}
