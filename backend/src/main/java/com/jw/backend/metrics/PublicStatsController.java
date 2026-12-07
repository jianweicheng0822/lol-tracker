package com.jw.backend.metrics;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;

/**
 * The unique-visitor count as a shields.io endpoint badge, for the README. Only the total is
 * public; everything else about usage stays behind the admin page.
 *
 * <p>The count is computed at most once an hour, so the endpoint costs nothing however often
 * it's fetched.</p>
 */
@RestController
public class PublicStatsController {

    static final Duration REFRESH = Duration.ofHours(1);
    static final String LABEL = "unique visitors (6 mo)";
    static final String COLOR = "c8aa6e";

    private final MetricsService metricsService;
    private final Clock clock;

    private long cachedCount;
    private Instant cachedAt;

    @Autowired
    public PublicStatsController(MetricsService metricsService) {
        this(metricsService, Clock.systemUTC());
    }

    PublicStatsController(MetricsService metricsService, Clock clock) {
        this.metricsService = metricsService;
        this.clock = clock;
    }

    @GetMapping("/api/stats/visitors-badge")
    public ResponseEntity<Map<String, Object>> visitorsBadge() {
        Map<String, Object> badge = Map.of(
                "schemaVersion", 1,
                "label", LABEL,
                "message", String.format(Locale.US, "%,d", visitors()),
                "color", COLOR,
                "cacheSeconds", (int) REFRESH.toSeconds());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(REFRESH).cachePublic())
                .body(badge);
    }

    private synchronized long visitors() {
        Instant now = clock.instant();
        if (cachedAt == null || !now.isBefore(cachedAt.plus(REFRESH))) {
            cachedCount = metricsService.uniqueVisitors();
            cachedAt = now;
        }
        return cachedCount;
    }
}
