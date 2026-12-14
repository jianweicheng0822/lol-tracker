/**
 * @file usePageTracking.ts
 * @description Reports each page view, and the first real interaction, to the server for the admin usage metrics.
 * @module frontend.hooks
 */
import { useEffect, useRef } from "react";
import { useLocation } from "react-router-dom";
import { trackEngaged, trackPageView } from "../api";
import { externalReferrer, pageName } from "../utils/visitor";

/**
 * Input that only a person produces. Not "scroll": the page scrolls itself on navigation, so a
 * bot would trigger it too; scrolling by hand comes with wheel, touch, keys or the scrollbar.
 */
export const ENGAGE_EVENTS = ["pointerdown", "pointermove", "keydown", "wheel", "touchstart"] as const;

/**
 * A listener that calls `send` once, on the first event a person produced. Events dispatched by
 * a script aren't trusted, so they don't count.
 */
export function onFirstHumanInput(send: () => void): (e: Pick<Event, "isTrusted">) => void {
  let done = false;
  return (e) => {
    if (done || !e.isTrusted) return;
    done = true;
    send();
  };
}

/**
 * Send a page view whenever the path changes (not on tab or query-string changes). The first one
 * also says which site the visitor came from. On the first real interaction of the page load, send
 * an "engaged" message: only visitors who interacted count, which leaves out scrapers that load
 * pages in a headless browser (on 2026-12-11 one added ~3,000 fake visitors). Does nothing in
 * development or on localhost (a `vite preview` build proxied to the live API), so local testing
 * doesn't show up in the numbers.
 */
export function usePageTracking(
  enabled = !import.meta.env.DEV && !["localhost", "127.0.0.1"].includes(window.location.hostname),
) {
  const { pathname } = useLocation();
  const first = useRef(true);
  const currentPath = useRef(pathname);

  useEffect(() => {
    currentPath.current = pathname;
    if (!enabled) return;
    const page = pageName(pathname);
    const referrer = first.current ? externalReferrer(document.referrer, window.location.hostname) : null;
    first.current = false;
    if (page) trackPageView(page, referrer);
  }, [pathname, enabled]);

  useEffect(() => {
    if (!enabled) return;
    const onInput = onFirstHumanInput(() => {
      stop();
      trackEngaged(pageName(currentPath.current) ?? "other");
    });
    const stop = () => ENGAGE_EVENTS.forEach((t) => window.removeEventListener(t, onInput, true));
    ENGAGE_EVENTS.forEach((t) => window.addEventListener(t, onInput, { capture: true, passive: true }));
    return stop;
  }, [enabled]);
}
