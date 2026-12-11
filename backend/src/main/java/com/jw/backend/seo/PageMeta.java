package com.jw.backend.seo;

import com.jw.backend.region.RiotRegion;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/**
 * What search engines and link previews see for one app page, worked out from the URL alone: no
 * Riot or database calls, so crawlers can't cost API quota or slow anything down.
 *
 * <p>Titles must match what the page sets once it runs ({@code useDocumentTitle} in the
 * frontend), or Google, which runs the JavaScript, shows the other one.</p>
 *
 * @param title       page title without the site name, or null for the site's default title
 * @param description plain-text description, or null for the site's default description
 * @param path        the page's path, percent-encoded, starting with "/"
 * @param indexable   whether search engines should list it (adds a canonical link) or not (noindex)
 * @param status      HTTP status: 404 for paths the app has no page for
 */
public record PageMeta(String title, String description, String path, boolean indexable, int status) {

    public static final String SITE = "https://loltracker.lol";
    /** Riot IDs: game name up to 16 characters, tag up to 5. Anything far longer isn't a player. */
    private static final int NAME_MAX = 40;

    static PageMeta home() {
        return new PageMeta(null, null, "/", true, 200);
    }

    /**
     * The page for a request path, given as its decoded segments (no empty ones).
     */
    public static PageMeta forSegments(List<String> s) {
        if (s.isEmpty()) return home();
        String first = s.getFirst();
        int n = s.size();

        if (n == 1) {
            return switch (first) {
                case "leaderboard" -> page("League of Legends Leaderboard",
                        "The top Challenger, Grandmaster and Master players in ranked solo queue, with LP, "
                                + "win rates and match history for every player.", "/leaderboard");
                case "multi-search" -> page("LoL Multi-Search",
                        "Paste your League of Legends lobby and see every player's rank, win rate and recent "
                                + "matches at once.", "/multi-search");
                case "terms" -> page("Terms of Service", null, "/terms");
                case "privacy" -> page("Privacy Policy", null, "/privacy");
                case "oauth-callback" -> hidden(null, "/oauth-callback");
                default -> notFound(s);
            };
        }
        if (first.equals("checkout") && n == 2 && (s.get(1).equals("success") || s.get(1).equals("cancel"))) {
            return hidden(null, encode(s));
        }
        if (first.equals("admin") && n == 2 && (s.get(1).equals("feedback") || s.get(1).equals("usage"))) {
            return hidden(null, encode(s));
        }
        if (first.equals("match") && n == 3 && isRegion(s.get(1))) {
            // Thousands of near-identical pages that nobody searches for: keep crawlers on player pages
            return hidden("Match details", encode(s));
        }
        if (first.equals("live") && n == 4 && isRegion(s.get(1)) && isRiotId(s.get(2), s.get(3))) {
            // Only means something while a game is on
            return hidden("Live game: " + s.get(2) + "#" + s.get(3), encode(s));
        }
        if (first.equals("player") && n == 4) {
            if (s.get(1).equals("puuid") && isRegion(s.get(2))) {
                // Same player as the readable /player/REGION/Name/Tag page, without a name to show
                return hidden(null, encode(s));
            }
            if (isRegion(s.get(1)) && isRiotId(s.get(2), s.get(3))) {
                String region = s.get(1).toUpperCase(Locale.ROOT);
                String riotId = s.get(2) + "#" + s.get(3);
                return page(riotId + ": LoL Stats & Match History",
                        riotId + "'s League of Legends stats on " + region + ": rank and LP history, recent "
                                + "matches with full scoreboards, champion stats and live game.",
                        encode(List.of("player", region, s.get(2), s.get(3))));
            }
        }
        return notFound(s);
    }

    private static PageMeta page(String title, String description, String path) {
        return new PageMeta(title, description, path, true, 200);
    }

    private static PageMeta hidden(String title, String path) {
        return new PageMeta(title, null, path, false, 200);
    }

    private static PageMeta notFound(List<String> s) {
        return new PageMeta("Page not found", null, encode(s), false, 404);
    }

    private static boolean isRegion(String code) {
        for (RiotRegion r : RiotRegion.values()) {
            if (r.name().equalsIgnoreCase(code)) return true;
        }
        return false;
    }

    private static boolean isRiotId(String name, String tag) {
        return !name.isBlank() && !tag.isBlank() && name.length() <= NAME_MAX && tag.length() <= NAME_MAX;
    }

    /** "/a/b c" from ["a", "b c"], each segment percent-encoded the way the frontend builds links. */
    static String encode(List<String> segments) {
        StringBuilder sb = new StringBuilder();
        for (String seg : segments) {
            sb.append('/').append(UriUtils.encodePathSegment(seg, StandardCharsets.UTF_8));
        }
        return sb.toString();
    }
}
