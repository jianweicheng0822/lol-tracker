import { useEffect, useRef, useState } from "react";
import { useLocation } from "react-router-dom";
import { STALE_DATA_EVENT } from "../api";
import { COLORS } from "../utils/colors";
import { formatAge } from "../utils/time";

/** The oldest stale data seen on one page, and how old it was when it arrived. */
type Notice = { path: string; since: number; age: string };

/**
 * A slim notice shown when the server answered with older data because Riot's API couldn't be
 * called (too busy). Shows the age of the oldest such data; goes away when the user changes page.
 */
export default function StaleDataNotice() {
  const { pathname } = useLocation();
  const [notice, setNotice] = useState<Notice | null>(null);
  // The router's path (not window.location, which a MemoryRouter doesn't change)
  const pathRef = useRef(pathname);
  useEffect(() => {
    pathRef.current = pathname;
  }, [pathname]);

  useEffect(() => {
    const onStale = (e: Event) => {
      const since = (e as CustomEvent<number>).detail;
      const path = pathRef.current;
      setNotice((prev) =>
        prev && prev.path === path && prev.since <= since
          ? prev
          : { path, since, age: formatAge(Date.now() - since) },
      );
    };
    window.addEventListener(STALE_DATA_EVENT, onStale);
    return () => window.removeEventListener(STALE_DATA_EVENT, onStale);
  }, []);

  // Only for the page it came from: navigating away hides it without an extra state update
  if (notice == null || notice.path !== pathname) return null;

  return (
    <div
      role="status"
      style={{
        position: "fixed",
        // Above the Feedback button (bottom-right), so they never overlap on a phone
        bottom: 68,
        left: "50%",
        transform: "translateX(-50%)",
        // max-content: left 50% would otherwise shrink it to half the screen on a phone
        width: "max-content",
        maxWidth: "calc(100vw - 32px)",
        boxSizing: "border-box",
        display: "flex",
        alignItems: "center",
        gap: 12,
        background: COLORS.surface,
        border: `1px solid ${COLORS.cardBorder}`,
        color: COLORS.textSecondary,
        padding: "8px 8px 8px 16px",
        borderRadius: 4,
        fontSize: 13,
        zIndex: 9000,
        boxShadow: "0 4px 16px rgba(0,0,0,0.4)",
      }}
    >
      <span>
        Riot's servers are busy, so some data here is from{" "}
        <strong style={{ color: COLORS.gold }}>{notice.age} ago</strong>. Reload in a minute for the latest.
      </span>
      <button
        type="button"
        aria-label="Dismiss"
        onClick={() => setNotice(null)}
        style={{
          background: "none",
          border: "none",
          color: COLORS.textTertiary,
          fontSize: 18,
          lineHeight: 1,
          cursor: "pointer",
          padding: "2px 6px",
        }}
      >
        ×
      </button>
    </div>
  );
}
