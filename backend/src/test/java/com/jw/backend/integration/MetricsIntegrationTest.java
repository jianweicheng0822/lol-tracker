package com.jw.backend.integration;

import com.jw.backend.metrics.MetricsReport;
import com.jw.backend.metrics.MetricsService;
import com.jw.backend.metrics.UsageEventService;
import com.jw.backend.security.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Usage events recorded through the real endpoints and aggregated by the real SQL. */
@TestPropertySource(properties = {"admin.usernames=metricsadmin", "metrics.zone=America/Denver"})
class MetricsIntegrationTest extends BaseIntegrationSupport {

    private static final String BROWSER = "Mozilla/5.0 (Windows NT 10.0) Chrome/130.0";
    private static final String A = "aaaaaaaaaaaaaaaa-1";
    private static final String B = "bbbbbbbbbbbbbbbb-1";
    private static final String C = "cccccccccccccccc-1";
    private static final String ADMIN_BROWSER = "dddddddddddddddd-1";
    private static final String SCRAPER = "eeeeeeeeeeeeeeee-1";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MetricsService metricsService;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private UsageEventService usageEventService;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM usage_events");
        jdbc.update("DELETE FROM archived_visitors");
    }

    @Test
    void trackEndpoint_savesPageViewAndReferrer() throws Exception {
        mockMvc.perform(post("/api/nav").contentType(MediaType.APPLICATION_JSON)
                .header("User-Agent", BROWSER).header("X-Visitor-Id", A)
                .content("{\"page\": \"leaderboard\", \"referrer\": \"www.reddit.com\"}"))
            .andExpect(status().isNoContent());

        List<Map<String, Object>> rows = waitForRows(2);
        assertEquals(List.of("page_view:leaderboard", "referral:reddit.com"),
                rows.stream().map(r -> r.get("event") + ":" + r.get("detail")).sorted().toList());
        assertTrue(rows.stream().allMatch(r -> A.equals(r.get("visitor_id"))));
    }

    @Test
    void featureCall_isRecordedByTheInterceptor_butBotsAreNot() throws Exception {
        String feedback = "{\"type\": \"idea\", \"message\": \"Add an ARAM tab please\"}";
        mockMvc.perform(post("/api/feedback").contentType(MediaType.APPLICATION_JSON)
                .header("User-Agent", "python-requests/2.31").content(feedback))
            .andExpect(status().isOk());
        mockMvc.perform(post("/api/feedback").contentType(MediaType.APPLICATION_JSON)
                .header("User-Agent", BROWSER).header("X-Visitor-Id", B).content(feedback))
            .andExpect(status().isOk());

        List<Map<String, Object>> rows = waitForRows(1);
        assertEquals("feedback", rows.get(0).get("event"));
        assertEquals(B, rows.get(0).get("visitor_id"));
    }

    @Test
    void report_countsVisitorsAndFeatures_withoutAdmins() throws Exception {
        LocalDate today = metricsService.today();
        insert(A, null, "page_view", "home", today);
        insert(A, null, "player_view", "NA", today);
        insert(A, null, "page_view", "home", today.minusDays(3));
        insert(B, null, "page_view", "player", today);
        insert(B, null, "referral", "reddit.com", today);
        insert(C, null, "page_view", "leaderboard", today);
        insert(C, null, "page_view", "home", today.minusDays(20));
        // The admin's browser, logged in once and anonymous later: none of it counts
        insert(ADMIN_BROWSER, "metricsadmin", "login", null, today.minusDays(10));
        insert(ADMIN_BROWSER, null, "page_view", "home", today);
        engaged(today, A, B, C, ADMIN_BROWSER);
        // A headless scraper: loads a page and calls the API, never interacts. Only "unverified".
        insert(SCRAPER, null, "page_view", "player", today);
        insert(SCRAPER, null, "player_view", "NA", today);

        MetricsReport report = metricsService.lastDays(7);

        assertEquals(new MetricsReport.Totals(3, 2, 2, 4, 1, 0, 1), report.totals());
        assertEquals(7, report.daily().size());
        MetricsReport.Day last = report.daily().get(6);
        assertEquals(today, last.date());
        assertEquals(new MetricsReport.Day(today, 3, 1, 3, 1), last);
        assertEquals(List.of(new MetricsReport.Count("player_view", 1, 1)), report.features());
        assertEquals(List.of(new MetricsReport.Count("reddit.com", 1, 1)), report.referrers());
        assertEquals(new MetricsReport.Count("home", 2, 1), report.pages().get(0));
        assertTrue(report.recent().stream().noneMatch(r -> r.visitor().startsWith("dddddd")));

        mockMvc.perform(get("/api/admin/usage?days=7")
                .header("Authorization", "Bearer " + jwtUtil.generateToken("metricsadmin")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totals.visitors").value(3))
            .andExpect(jsonPath("$.daily.length()").value(7))
            .andExpect(jsonPath("$.zone").value("America/Denver"));
        mockMvc.perform(get("/api/admin/usage")
                .header("Authorization", "Bearer " + jwtUtil.generateToken("someoneelse")))
            .andExpect(status().isNotFound());
    }

    @Test
    void report_countsTheOAuthRedirectAsAnAction_andLeavesOutOtherIpEvents() {
        LocalDate today = metricsService.today();
        String oauthHop = "ip-0123456789abcdef01234567";
        insert(A, null, "page_view", "home", today);
        // A, signing in with Google: the callback is a redirect without the visitor header
        insert(oauthHop, null, "login_oauth", "google", today);
        // Scripts polling the API without the visitor header (saved before they were skipped)
        insert("ip-aaaaaaaaaaaaaaaaaaaaaaaa", null, "leaderboard", "EUW", today);
        insert("ip-bbbbbbbbbbbbbbbbbbbbbbbb", null, "page_view", "home", today.minusDays(1));
        engaged(today, A);

        MetricsReport report = metricsService.lastDays(7);

        assertEquals(new MetricsReport.Totals(1, 1, 0, 1, 1, 0, 0), report.totals());
        assertEquals(new MetricsReport.Day(today, 1, 1, 1, 1), report.daily().get(6));
        assertEquals(new MetricsReport.Day(today.minusDays(1), 0, 0, 0, 0), report.daily().get(5));
        assertEquals(List.of(new MetricsReport.Count("login_oauth", 1, 0)), report.features());
        assertEquals(List.of(new MetricsReport.Count("home", 1, 1)), report.pages());
        assertTrue(report.recent().stream().noneMatch(r -> "leaderboard".equals(r.event())));
    }

    @Test
    void uniqueVisitors_countsKnownIdsOnce_withoutAdminsOrIpIds() {
        LocalDate today = metricsService.today();
        insert(A, null, "page_view", "home", today.minusDays(40));
        insert(A, null, "page_view", "home", today);
        insert(B, null, "page_view", "home", today);
        // B's browser later logged in as an admin: that browser never counts
        insert(B, "metricsadmin", "login", null, today);
        insert("cccccccccccccccc-1", null, "player_view", "NA", today.minusDays(100));
        insert("ip-0123456789abcdef01234567", null, "login_oauth", "google", today);
        engaged(today, A, B);
        engaged(today.minusDays(100), "cccccccccccccccc-1");
        insert(SCRAPER, null, "page_view", "player", today);

        assertEquals(2, metricsService.uniqueVisitors());
    }

    @Test
    void purgeOld_keepsPurgedVisitorsInTheAllTimeCount_butNotAdmins() {
        LocalDate today = metricsService.today();
        insert(A, null, "page_view", "home", today.minusDays(200));
        insert(A, null, "page_view", "home", today);
        insert(C, null, "page_view", "home", today.minusDays(200));
        // An admin's browser, entirely past the retention window
        insert(ADMIN_BROWSER, "metricsadmin", "login", null, today.minusDays(200));
        insert("ip-0123456789abcdef01234567", null, "login_oauth", "google", today.minusDays(200));
        engaged(today.minusDays(200), A, C, ADMIN_BROWSER);
        // Never interacted: not archived, never counted
        insert(SCRAPER, null, "page_view", "player", today.minusDays(200));
        assertEquals(2, metricsService.uniqueVisitors());

        usageEventService.purgeOld();
        // Running it again changes nothing
        usageEventService.purgeOld();

        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM usage_events", Integer.class));
        assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM archived_visitors", Integer.class));
        assertEquals(2, metricsService.uniqueVisitors());
    }

    @Test
    void migrationBackfill_marksPastVisitorsEngaged_exceptThe1211Scraper() throws Exception {
        insertAt(A, "page_view", "2026-12-01T18:00:00Z");
        // First seen during the scraper's hours, one page, never again: left out
        insertAt(SCRAPER, "page_view", "2026-12-11T19:30:00Z");
        insertAt(SCRAPER, "player_view", "2026-12-11T19:30:01Z");
        // First seen then too, but came back the next day: a person
        insertAt(B, "page_view", "2026-12-11T20:00:00Z");
        insertAt(B, "page_view", "2026-12-12T16:00:00Z");
        // First seen then, two pages the same day: a person
        insertAt(C, "page_view", "2026-12-11T21:00:00Z");
        insertAt(C, "page_view", "2026-12-11T21:05:00Z");
        insertAt("ip-0123456789abcdef01234567", "login_oauth", "2026-12-01T18:00:00Z");

        String sql = new String(getClass().getResourceAsStream("/db/migration/V13__add_engaged_events.sql")
                .readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        int insert = sql.indexOf("INSERT INTO");
        jdbc.update(sql.substring(insert, sql.indexOf(";", insert)));

        assertEquals(List.of(A, B, C), jdbc.queryForList(
                "SELECT visitor_id FROM usage_events WHERE event = 'engaged' ORDER BY visitor_id", String.class));
        assertEquals(Timestamp.from(java.time.Instant.parse("2026-12-11T20:00:00Z")), jdbc.queryForObject(
                "SELECT created_at FROM usage_events WHERE event = 'engaged' AND visitor_id = ?", Timestamp.class, B));
    }

    @Test
    void newcomers_countsFirstTimeVisitorsInTheWindow_andWhoInteracted() {
        java.time.Instant from = java.time.Instant.parse("2026-12-11T19:00:00Z");
        java.time.Instant to = from.plus(java.time.Duration.ofHours(1));
        insertAt(A, "page_view", "2026-12-10T19:00:00Z");
        insertAt(A, "page_view", "2026-12-11T19:10:00Z");
        insertAt(B, "page_view", "2026-12-11T19:20:00Z");
        insertAt(B, "engaged", "2026-12-11T19:20:05Z");
        insertAt(B, "referral", "reddit.com", "2026-12-11T19:20:00Z");
        insertAt(SCRAPER, "page_view", "player", "2026-12-11T19:30:00Z");
        insertAt(C, "page_view", "player", "2026-12-11T19:31:00Z");
        insertAt(ADMIN_BROWSER, "page_view", "2026-12-11T19:40:00Z");
        jdbc.update("INSERT INTO usage_events (event, visitor_id, username, created_at) VALUES ('login', ?, 'metricsadmin', ?)",
                ADMIN_BROWSER, Timestamp.from(java.time.Instant.parse("2026-12-11T19:41:00Z")));

        MetricsService.Newcomers n = metricsService.newcomers(from, to);

        // B, SCRAPER, C are new (A came before, the admin never counts); only B interacted
        assertEquals(3, n.total());
        assertEquals(1, n.engaged());
        assertEquals(new MetricsReport.Count("player", 2, 2), n.pages().get(0));
        assertEquals(List.of(new MetricsReport.Count("reddit.com", 1, 1)), n.referrers());
    }

    private void engaged(LocalDate day, String... visitors) {
        for (String v : visitors) insert(v, null, "engaged", "home", day);
    }

    private void insertAt(String visitor, String event, String isoInstant) {
        insertAt(visitor, event, "home", isoInstant);
    }

    private void insertAt(String visitor, String event, String detail, String isoInstant) {
        jdbc.update("INSERT INTO usage_events (event, visitor_id, detail, created_at) VALUES (?, ?, ?, ?)",
                event, visitor, detail, Timestamp.from(java.time.Instant.parse(isoInstant)));
    }

    private void insert(String visitor, String username, String event, String detail, LocalDate day) {
        Timestamp at = Timestamp.from(day.atTime(LocalTime.NOON).atZone(metricsService.zone()).toInstant());
        jdbc.update("INSERT INTO usage_events (event, visitor_id, username, detail, created_at) VALUES (?, ?, ?, ?, ?)",
                event, visitor, username, detail, at);
    }

    /** Events are saved on a background thread; wait briefly for them. */
    private List<Map<String, Object>> waitForRows(int expected) throws InterruptedException {
        List<Map<String, Object>> rows = List.of();
        for (int i = 0; i < 50; i++) {
            rows = jdbc.queryForList("SELECT event, detail, visitor_id FROM usage_events");
            if (rows.size() >= expected) break;
            Thread.sleep(100);
        }
        Thread.sleep(200);
        rows = jdbc.queryForList("SELECT event, detail, visitor_id FROM usage_events");
        assertEquals(expected, rows.size(), "rows: " + rows);
        return rows;
    }
}
