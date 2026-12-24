package com.jw.backend.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneOffset;

/** Site-wide allowance of paid AI requests per UTC day and month, counted in the database. */
@Component
public class AiBudget {

    private static final Logger log = LoggerFactory.getLogger(AiBudget.class);

    private final JdbcTemplate jdbc;

    public AiBudget(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Count one request, before it is sent. The daily limit is checked by the database in the same
     * step as the count, so requests at the same moment can't slip past it.
     *
     * @return false when a limit is reached, or when the count can't be saved: no count, no spending
     */
    public synchronized boolean tryReserve(String feature, int dailyLimit, int monthlyLimit) {
        if (dailyLimit <= 0) return false;
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        try {
            Integer thisMonth = jdbc.queryForObject("SELECT COALESCE(SUM(calls), 0) FROM ai_usage WHERE feature = ? AND day >= ?",
                    Integer.class, feature, today.withDayOfMonth(1));
            if (thisMonth == null || thisMonth >= monthlyLimit) {
                log.warn("AI budget: {} reached its monthly limit of {}", feature, monthlyLimit);
                return false;
            }
            boolean reserved = jdbc.update("""
                    INSERT INTO ai_usage (feature, day, calls) VALUES (?, ?, 1)
                    ON CONFLICT (feature, day) DO UPDATE SET calls = ai_usage.calls + 1 WHERE ai_usage.calls < ?
                    """, feature, today, dailyLimit) == 1;
            if (!reserved) log.warn("AI budget: {} reached its daily limit of {}", feature, dailyLimit);
            return reserved;
        } catch (DataAccessException e) {
            log.error("AI budget: couldn't count a {} request, so it isn't made: {}", feature, e.getMessage());
            return false;
        }
    }
}
