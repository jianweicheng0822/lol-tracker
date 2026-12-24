package com.jw.backend.integration;

import com.jw.backend.service.AiBudget;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** The counts that bound the OpenAI bill, in a real PostgreSQL. */
class AiBudgetIntegrationTest extends BaseIntegrationSupport {

    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void clear() {
        jdbc.update("DELETE FROM ai_usage WHERE feature LIKE 'test%'");
    }

    @Test
    void aRestartDoesNotResetTheDay() {
        for (int i = 0; i < 3; i++) assertTrue(new AiBudget(jdbc).tryReserve("test", 3, 100));
        assertFalse(new AiBudget(jdbc).tryReserve("test", 3, 100));
        assertTrue(new AiBudget(jdbc).tryReserve("test-other", 3, 100));
    }

    @Test
    void theMonthAddsUpItsDaysAndLeavesOutTheLastMonth() {
        LocalDate firstOfMonth = LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1);
        jdbc.update("INSERT INTO ai_usage VALUES ('test', ?, 50)", firstOfMonth.minusDays(1));
        AiBudget budget = new AiBudget(jdbc);
        assertTrue(budget.tryReserve("test", 10, 2));
        assertTrue(budget.tryReserve("test", 10, 2));
        assertFalse(budget.tryReserve("test", 10, 2));
    }

    @Test
    void manyAtOnceCannotPassTheLimit() {
        // Separate objects, as with two servers during a deploy
        long allowed = IntStream.range(0, 40).parallel().filter(i -> new AiBudget(jdbc).tryReserve("test", 7, 100)).count();
        assertEquals(7, allowed);
    }

    @Test
    void withoutACountNothingIsSpent() {
        JdbcTemplate down = mock(JdbcTemplate.class);
        when(down.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenThrow(new DataAccessResourceFailureException("down"));
        assertFalse(new AiBudget(down).tryReserve("test", 10, 10));
        assertFalse(new AiBudget(jdbc).tryReserve("test", 0, 10));
    }
}
