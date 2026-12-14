-- From now on a visitor counts only once the browser reports a real interaction (scroll, click,
-- touch, key or mouse move) as an 'engaged' event. Scrapers that load pages in a headless browser
-- run the page's JavaScript, so they send page views and feature calls, but not interactions.
--
-- Everyone seen before this migration is backfilled as engaged at their first visit, so history
-- keeps counting, except the scraper of 2026-12-11. Between 19:00 and 22:30 UTC (12:00-15:30
-- Denver) it loaded ~3,000 player pages from residential proxies, each as a new visitor that
-- viewed one page and never came back (see Cloudflare security analytics for that day). A real
-- person who first came in that window, viewed one page and never returned is left out as well;
-- at the usual rate (~2 new visitors an hour) that is a handful.
INSERT INTO usage_events (event, visitor_id, detail, created_at)
SELECT 'engaged', visitor_id, 'backfill', MIN(created_at)
FROM usage_events
WHERE visitor_id NOT LIKE 'ip-%'
GROUP BY visitor_id
HAVING NOT (
    MIN(created_at) >= TIMESTAMPTZ '2026-12-11 19:00:00+00'
    AND MIN(created_at) < TIMESTAMPTZ '2026-12-11 22:30:00+00'
    AND MAX(created_at) < TIMESTAMPTZ '2026-12-12 00:00:00+00'
    AND COUNT(*) FILTER (WHERE event = 'page_view') <= 1
);

CREATE INDEX idx_usage_events_engaged ON usage_events (visitor_id) WHERE event = 'engaged';
