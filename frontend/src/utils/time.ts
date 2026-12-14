/**
 * @file time.ts
 * @description Small time formatting helpers.
 * @module frontend.utils
 */

/** "Updated just now", "Updated 5 min ago", "Updated 2 h ago". */
export function formatUpdatedAgo(timestamp: number, now: number): string {
  const minutes = Math.floor((now - timestamp) / 60000);
  if (minutes < 1) return "Updated just now";
  if (minutes < 60) return `Updated ${minutes} min ago`;
  return `Updated ${Math.floor(minutes / 60)} h ago`;
}

/** "5 minutes", "2 hours"; under a minute counts as 1 minute. */
export function formatAge(ms: number): string {
  const minutes = Math.max(1, Math.round(ms / 60_000));
  if (minutes < 60) return `${minutes} minute${minutes === 1 ? "" : "s"}`;
  const hours = Math.round(minutes / 60);
  return `${hours} hour${hours === 1 ? "" : "s"}`;
}
