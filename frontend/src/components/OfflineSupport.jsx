"use client";

import { useEffect } from "react";

export default function OfflineSupport() {
  useEffect(() => {
    if (!("serviceWorker" in navigator)) return;
    async function setUp() {
      await navigator.serviceWorker.register("/sw.js");
      await navigator.serviceWorker.ready;
      // Files loaded before the worker started are saved here, so one visit is enough.
      const loaded = performance
        .getEntriesByType("resource")
        .map((entry) => entry.name)
        .filter((name) => name.startsWith(`${location.origin}/_next/static/`));
      const cache = await caches.open("krikbuzz-v1");
      await cache.addAll([...loaded, location.pathname, "/api/matches/demo/scorecard"]);
    }
    setUp().catch(() => {});
  }, []);

  return null;
}
