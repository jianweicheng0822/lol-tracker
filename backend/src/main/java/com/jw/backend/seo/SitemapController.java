package com.jw.backend.seo;

import com.jw.backend.region.RiotRegion;
import com.jw.backend.service.LeaderboardPrefetchService;
import com.jw.backend.service.LeaderboardService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * /sitemap.xml for search engines: the site's main pages plus the top ranked players' pages.
 *
 * <p>Players come from the leaderboard snapshot the prefetch job already keeps in Redis, so
 * building it never calls Riot. Rows whose Riot ID isn't resolved yet are left out.</p>
 */
@RestController
public class SitemapController {

    static final List<String> STATIC_PATHS = List.of("/", "/leaderboard", "/multi-search", "/terms", "/privacy");
    static final List<String> TIERS = List.of("challenger", "grandmaster");
    static final String QUEUE = "RANKED_SOLO_5x5";

    private final LeaderboardPrefetchService prefetch;

    public SitemapController(LeaderboardPrefetchService prefetch) {
        this.prefetch = prefetch;
    }

    @GetMapping("/sitemap.xml")
    public ResponseEntity<String> sitemap() {
        Set<String> paths = new LinkedHashSet<>(STATIC_PATHS);
        for (RiotRegion region : LeaderboardService.LEADERBOARD_REGIONS) {
            for (String tier : TIERS) {
                prefetch.getCached(tier, QUEUE, region).ifPresent(entries -> {
                    for (LeaderboardPrefetchService.ResolvedEntry e : entries) {
                        String path = playerPath(region, e.summonerName());
                        if (path != null) paths.add(path);
                    }
                });
            }
        }

        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                .append("<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">\n");
        for (String path : paths) {
            xml.append("  <url><loc>").append(HtmlUtils.htmlEscape(PageMeta.SITE + path, "UTF-8"))
                    .append("</loc></url>\n");
        }
        xml.append("</urlset>\n");
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePublic())
                .contentType(new MediaType(MediaType.APPLICATION_XML, StandardCharsets.UTF_8))
                .body(xml.toString());
    }

    /** The player's page as listed by {@link PageMeta}, or null when "Name#Tag" isn't usable. */
    static String playerPath(RiotRegion region, String riotId) {
        if (riotId == null) return null;
        int hash = riotId.lastIndexOf('#');
        if (hash <= 0) return null;
        String name = riotId.substring(0, hash).trim();
        String tag = riotId.substring(hash + 1).trim();
        PageMeta meta = PageMeta.forSegments(List.of("player", region.name(), name, tag));
        return meta.indexable() ? meta.path() : null;
    }
}
