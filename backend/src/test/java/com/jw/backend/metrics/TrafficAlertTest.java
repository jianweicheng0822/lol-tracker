package com.jw.backend.metrics;

import org.junit.jupiter.api.Test;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class TrafficAlertTest {

    private static final Instant NOW = Instant.parse("2026-12-11T20:00:00Z");
    private static final Instant HOUR_AGO = NOW.minus(TrafficAlert.WINDOW);
    private static final Instant WEEK_START = HOUR_AGO.minus(TrafficAlert.BASELINE);

    private final MetricsService metrics = mock(MetricsService.class);
    private final JavaMailSender mail = mock(JavaMailSender.class);

    private static MetricsService.Newcomers newcomers(long total, long engaged) {
        return new MetricsService.Newcomers(total, engaged,
                List.of(new MetricsReport.Count("player", total, total)),
                List.of(new MetricsReport.Count("reddit.com", 3, 3)));
    }

    private TrafficAlert alert(Clock clock) {
        return new TrafficAlert(metrics, mail, "me@example.com", "", "https://loltracker.lol", 50, 10, clock);
    }

    private TrafficAlert alertAt(Instant now) {
        return alert(Clock.fixed(now, ZoneOffset.UTC));
    }

    /** 168 new visitors over the week before = 1 an hour. */
    private void usualWeek() {
        when(metrics.newcomers(WEEK_START, HOUR_AGO)).thenReturn(newcomers(168, 150));
    }

    @Test
    void scraperSpike_sendsAutomatedAlert() {
        when(metrics.newcomers(HOUR_AGO, NOW)).thenReturn(newcomers(3000, 6));
        usualWeek();

        alertAt(NOW).check();

        SimpleMailMessage msg = captureSent();
        assertEquals("[LoLTracker Alert] 3,000 new visitors in the last hour (looks automated)", msg.getSubject());
        assertTrue(msg.getText().contains("Interacted with the page: 6 (0%)"), msg.getText());
        assertTrue(msg.getText().contains("Cloudflare"), msg.getText());
        assertTrue(msg.getText().contains("Usual (last 7 days):      1.0 an hour"), msg.getText());
    }

    @Test
    void realSurge_saysRealPeople() {
        when(metrics.newcomers(HOUR_AGO, NOW)).thenReturn(newcomers(200, 150));
        usualWeek();

        alertAt(NOW).check();

        SimpleMailMessage msg = captureSent();
        assertTrue(msg.getSubject().endsWith("(looks like real people)"), msg.getSubject());
        assertTrue(msg.getText().contains("reddit.com"), msg.getText());
    }

    @Test
    void normalHour_sendsNothing_andSkipsTheWeekQuery() {
        when(metrics.newcomers(HOUR_AGO, NOW)).thenReturn(newcomers(4, 3));

        alertAt(NOW).check();

        verify(mail, never()).send(any(SimpleMailMessage.class));
        verify(metrics, times(1)).newcomers(any(), any());
    }

    @Test
    void manyVisitorsButUsualForThisSite_sendsNothing() {
        when(metrics.newcomers(HOUR_AGO, NOW)).thenReturn(newcomers(60, 50));
        // 1,680 a week = 10 an hour; 60 is under 10x that
        when(metrics.newcomers(WEEK_START, HOUR_AGO)).thenReturn(newcomers(1680, 1500));

        alertAt(NOW).check();

        verify(mail, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void secondSpikeWithinCooldown_sendsOnlyOnce() {
        Instant later = NOW.plus(Duration.ofMinutes(15));
        when(metrics.newcomers(any(), any())).thenReturn(newcomers(3000, 6));
        when(metrics.newcomers(any(), eq(HOUR_AGO))).thenReturn(newcomers(168, 150));
        when(metrics.newcomers(any(), eq(later.minus(TrafficAlert.WINDOW)))).thenReturn(newcomers(168, 150));

        MutableClock clock = new MutableClock(NOW);
        TrafficAlert alert = alert(clock);
        alert.check();
        clock.now = later;
        alert.check();
        clock.now = NOW.plus(TrafficAlert.COOLDOWN).plusSeconds(1);
        when(metrics.newcomers(any(), eq(clock.now.minus(TrafficAlert.WINDOW)))).thenReturn(newcomers(168, 150));
        alert.check();

        verify(mail, times(2)).send(any(SimpleMailMessage.class));
    }

    @Test
    void withoutMailSettings_doesNothing() {
        new TrafficAlert(metrics, null, "me@example.com", "", "", 50, 10, Clock.systemUTC()).check();
        new TrafficAlert(metrics, mail, "", "", "", 50, 10, Clock.systemUTC()).check();
        verifyNoInteractions(metrics, mail);
    }

    @Test
    void looksAutomated_usesTheInteractionShare() {
        assertTrue(TrafficAlert.looksAutomated(newcomers(100, 29)));
        assertFalse(TrafficAlert.looksAutomated(newcomers(100, 30)));
        assertFalse(TrafficAlert.looksAutomated(newcomers(0, 0)));
    }

    private SimpleMailMessage captureSent() {
        var captor = org.mockito.ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(captor.capture());
        return captor.getValue();
    }

    private static final class MutableClock extends Clock {
        Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
