package com.jw.backend.metrics;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PublicStatsControllerTest {

    /** A clock the test can move forward. */
    private static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-12-07T12:00:00Z");
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    private final MetricsService metrics = mock(MetricsService.class);
    private final MutableClock clock = new MutableClock();
    private final PublicStatsController controller = new PublicStatsController(metrics, clock);

    @Test
    void visitorsBadge_isAShieldsEndpointBadge() {
        when(metrics.uniqueVisitors()).thenReturn(1183L);

        ResponseEntity<Map<String, Object>> res = controller.visitorsBadge();

        assertEquals(Map.of("schemaVersion", 1, "label", "unique visitors (6 mo)", "message", "1,183",
                "color", "c8aa6e", "cacheSeconds", 3600), res.getBody());
        assertTrue(res.getHeaders().getCacheControl().contains("max-age=3600"));
    }

    @Test
    void visitorsBadge_countsAtMostOnceAnHour() {
        when(metrics.uniqueVisitors()).thenReturn(10L, 12L);

        controller.visitorsBadge();
        clock.now = clock.now.plus(Duration.ofMinutes(59));
        assertEquals("10", controller.visitorsBadge().getBody().get("message"));
        verify(metrics, times(1)).uniqueVisitors();

        clock.now = clock.now.plus(Duration.ofMinutes(1));
        assertEquals("12", controller.visitorsBadge().getBody().get("message"));
        verify(metrics, times(2)).uniqueVisitors();
    }
}
