import "./globals.css";
import OfflineSupport from "@/components/OfflineSupport";

export const metadata = {
  manifest: "/manifest.webmanifest",
  title: "Krikbuzz Live — Real-Time Cricket Match Centre",
  description:
    "Ball-by-ball live cricket match centre with AI commentary, Ask the Match, predictions, leaderboard, and moderated fan chat."
};

export const viewport = {
  width: "device-width",
  initialScale: 1,
  themeColor: "#080d0b"
};

/**
 * Root layout for Krikbuzz Live (static export, JS-only).
 * @param {{children: React.ReactNode}} props
 */
export default function RootLayout({ children }) {
  return (
    <html lang="en" className="dark">
      <body className="min-h-screen bg-[var(--bg)] text-[var(--text)] antialiased selection:bg-emerald-500/30 selection:text-emerald-100">
        {children}
        <OfflineSupport />
      </body>
    </html>
  );
}
