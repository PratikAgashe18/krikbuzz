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
  themeColor: [
    { media: "(prefers-color-scheme: light)", color: "#F2F4F7" },
    { media: "(prefers-color-scheme: dark)", color: "#0F1216" }
  ]
};

// Runs synchronously before first paint to prevent a flash of the wrong theme on reload.
const THEME_INIT_SCRIPT = `(function(){try{var k="krikbuzz-theme",s=localStorage.getItem(k),t=(s==="light"||s==="dark")?s:(window.matchMedia&&window.matchMedia("(prefers-color-scheme: dark)").matches?"dark":"light");var r=document.documentElement;r.setAttribute("data-theme",t);r.classList.toggle("dark",t==="dark");r.style.colorScheme=t;var m=document.querySelector('meta[name="theme-color"]');if(m)m.setAttribute("content",t==="dark"?"#0F1216":"#F2F4F7");}catch(e){}})();`;

/**
 * Root layout for Krikbuzz Live (static export, JS-only).
 * @param {{children: React.ReactNode}} props
 */
export default function RootLayout({ children }) {
  return (
    <html lang="en" suppressHydrationWarning>
      <head>
        <meta name="theme-color" content="#F2F4F7" />
        <script dangerouslySetInnerHTML={{ __html: THEME_INIT_SCRIPT }} />
      </head>
      <body className="min-h-screen bg-[var(--bg)] text-[var(--text)] antialiased selection:bg-[var(--primary-soft)] selection:text-[var(--text)]">
        {children}
        <OfflineSupport />
      </body>
    </html>
  );
}
