package com.jw.backend.metrics;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

/**
 * Emails as soon as far more new visitors arrive than usual, and says whether they look like real
 * people or a scraper. On 2026-12-11 a scraper added ~3,000 fake visitors and used up the Riot
 * budget, and nobody noticed for three days.
 *
 * <p>Every 15 minutes it looks at the last hour: an alert needs at least {@code minNew} new
 * visitors and {@code multiplier} times the hourly average of the week before. The tell is how
 * many of them interacted (scroll, click, touch, key, mouse move): people almost always do,
 * headless scrapers don't. At most one alert per {@link #COOLDOWN}.</p>
 */
@Component
public class TrafficAlert {

    private static final Logger log = LoggerFactory.getLogger(TrafficAlert.class);
    static final String SUBJECT_PREFIX = "[LoLTracker Alert] ";
    static final Duration WINDOW = Duration.ofHours(1);
    static final Duration BASELINE = Duration.ofDays(7);
    static final Duration COOLDOWN = Duration.ofHours(6);
    /** Below this share of interacting newcomers, the spike looks automated. */
    static final double HUMAN_SHARE = 0.3;

    private final MetricsService metrics;
    private final JavaMailSender mailSender;
    private final String toEmail;
    private final String fromEmail;
    private final String dashboardUrl;
    private final int minNew;
    private final double multiplier;
    private final Clock clock;

    private Instant lastSent;

    @Autowired
    public TrafficAlert(MetricsService metrics,
                        ObjectProvider<JavaMailSender> mailSender,
                        @Value("${metrics.digest-email:}") String toEmail,
                        @Value("${spring.mail.username:}") String fromEmail,
                        @Value("${app.base-url:}") String baseUrl,
                        @Value("${metrics.alert.min-new-visitors:50}") int minNew,
                        @Value("${metrics.alert.multiplier:10}") double multiplier) {
        this(metrics, mailSender.getIfAvailable(), toEmail, fromEmail, baseUrl, minNew, multiplier, Clock.systemUTC());
    }

    TrafficAlert(MetricsService metrics, JavaMailSender mailSender, String toEmail, String fromEmail,
                 String baseUrl, int minNew, double multiplier, Clock clock) {
        this.metrics = metrics;
        this.mailSender = mailSender;
        this.toEmail = toEmail == null ? "" : toEmail.strip();
        this.fromEmail = fromEmail == null || fromEmail.isBlank() ? this.toEmail : fromEmail.strip();
        this.dashboardUrl = (baseUrl == null ? "" : baseUrl.strip().replaceAll("/+$", "")) + "/admin/usage";
        this.minNew = minNew;
        this.multiplier = multiplier;
        this.clock = clock;
    }

    @Scheduled(cron = "${metrics.alert.cron:0 */15 * * * *}")
    public synchronized void check() {
        if (mailSender == null || toEmail.isEmpty()) return;
        Instant now = clock.instant();
        if (lastSent != null && now.isBefore(lastSent.plus(COOLDOWN))) return;
        try {
            MetricsService.Newcomers hour = metrics.newcomers(now.minus(WINDOW), now);
            if (hour.total() < minNew) return;
            Instant weekStart = now.minus(WINDOW).minus(BASELINE);
            double hourlyAvg = metrics.newcomers(weekStart, now.minus(WINDOW)).total()
                    / (double) (BASELINE.toHours());
            if (hour.total() < multiplier * hourlyAvg) return;

            mailSender.send(buildMessage(hour, hourlyAvg));
            lastSent = now;
            log.info("Traffic alert sent: {} new visitors in the last hour ({} interacted)", hour.total(), hour.engaged());
        } catch (MailException | DataAccessException e) {
            log.warn("Couldn't check or send the traffic alert: {}", e.getMessage());
        }
    }

    SimpleMailMessage buildMessage(MetricsService.Newcomers hour, double hourlyAvg) {
        boolean automated = looksAutomated(hour);
        SimpleMailMessage mail = new SimpleMailMessage();
        mail.setTo(toEmail);
        mail.setFrom(fromEmail);
        mail.setSubject(SUBJECT_PREFIX + String.format(Locale.US, "%,d new visitors in the last hour (%s)",
                hour.total(), automated ? "looks automated" : "looks like real people"));
        mail.setText(body(hour, hourlyAvg, automated));
        return mail;
    }

    static boolean looksAutomated(MetricsService.Newcomers hour) {
        return hour.total() > 0 && (double) hour.engaged() / hour.total() < HUMAN_SHARE;
    }

    private String body(MetricsService.Newcomers hour, double hourlyAvg, boolean automated) {
        long pct = hour.total() == 0 ? 0 : Math.round(100.0 * hour.engaged() / hour.total());
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, "New visitors, last hour:  %,d%n", hour.total()));
        sb.append(String.format(Locale.US, "Usual (last 7 days):      %.1f an hour%n", hourlyAvg));
        sb.append(String.format(Locale.US, "Interacted with the page: %,d (%d%%)%n%n", hour.engaged(), pct));
        if (automated) {
            sb.append("""
                    Looks automated: most of them never scrolled, clicked, touched or typed. Real
                    people almost always do. Only the ones who interacted count in the metrics.

                    What to do: open Cloudflare > loltracker.lol > Security > Analytics for this
                    hour, look at the user agents and networks, and add a Managed Challenge rule
                    for them (like the one for the 2026-12-11 scraper). Riot lookups may be slow
                    meanwhile; pages fall back to cached data.
                    """);
        } else {
            sb.append("""
                    Looks like real people: most of them interacted with the page. Maybe a link
                    was shared somewhere; "Came from" below may say where.

                    What to do: watch the site. If pages say "Riot's servers are busy", the Riot
                    API budget is used up; the production key raises it a lot.
                    """);
        }
        section(sb, "Pages", hour.pages());
        section(sb, "Came from", hour.referrers());
        sb.append("\n--\nNo other alert for ").append(COOLDOWN.toHours()).append(" hours. Dashboard: ")
                .append(dashboardUrl).append('\n');
        return sb.toString();
    }

    private static void section(StringBuilder sb, String title, List<MetricsReport.Count> rows) {
        if (rows.isEmpty()) return;
        sb.append('\n').append(title).append(":\n");
        for (MetricsReport.Count c : rows) {
            sb.append(String.format(Locale.US, "  %-24s %,6d visitors%n", c.name(), c.visitors()));
        }
    }
}
