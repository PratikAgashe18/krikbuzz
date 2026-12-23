"use client";

import { Suspense } from "react";
import { useSearchParams } from "next/navigation";
import MatchCentre from "@/components/MatchCentre";

function MatchByQueryInner() {
  const params = useSearchParams();
  const id = params.get("id") || "demo";
  return <MatchCentre matchId={id} />;
}

export default function MatchByQueryPage() {
  return (
    <Suspense
      fallback={
        <div className="min-h-screen bg-[var(--bg)] p-6 text-center text-xs text-[var(--muted)]">
          Loading match…
        </div>
      }
    >
      <MatchByQueryInner />
    </Suspense>
  );
}
