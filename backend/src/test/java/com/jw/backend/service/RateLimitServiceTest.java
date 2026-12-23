/**
 * @file RateLimitServiceTest.java
 * @description Unit tests for the rate limiting service per-user request throttling.
 * @module backend.test
 */
package com.jw.backend.service;

import com.jw.backend.exception.RateLimitException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Validate the {@link RateLimitService} for enforcing per-user request limits,
 * bypassing limits for PRO users, and tracking users independently.
 */
class RateLimitServiceTest {

    private RateLimitService rateLimitService;

    @BeforeEach
    void setUp() {
        rateLimitService = new RateLimitService();
    }

    /** New "who threw?" verdicts: 10 per visitor per hour, and a daily cap for the whole site. */
    @Test
    void tryReserveRoast_limitsEachVisitorAndTheSite() {
        for (int i = 0; i < 10; i++) assertTrue(rateLimitService.tryReserveRoast("1.1.1.1"));
        assertFalse(rateLimitService.tryReserveRoast("1.1.1.1"));
        assertTrue(rateLimitService.tryReserveRoast("2.2.2.2"));

        rateLimitService.setRoastDailyLimit(12);
        assertTrue(rateLimitService.tryReserveRoast("3.3.3.3"));
        assertFalse(rateLimitService.tryReserveRoast("4.4.4.4"));
        rateLimitService.reset();
        assertTrue(rateLimitService.tryReserveRoast("4.4.4.4"));
    }

    /** Verify that PRO-tier users are never rate limited. */
    @Test
    void checkRateLimit_proUser_neverThrows() {
        for (int i = 0; i < 20; i++) {
            assertDoesNotThrow(() -> rateLimitService.checkRateLimit("user1", 1));
        }
    }

    /** Verify that free-tier users are allowed up to five requests. */
    @Test
    void checkRateLimit_freeUser_allowsUpToFiveRequests() {
        for (int i = 0; i < 5; i++) {
            assertDoesNotThrow(() -> rateLimitService.checkRateLimit("user1", 0));
        }
    }

    /** Verify that the sixth request from a free-tier user throws RateLimitException. */
    @Test
    void checkRateLimit_freeUser_throwsOnSixthRequest() {
        for (int i = 0; i < 5; i++) {
            rateLimitService.checkRateLimit("user1", 0);
        }

        assertThrows(RateLimitException.class, () -> rateLimitService.checkRateLimit("user1", 0));
    }

    /** Verify that rate limits are tracked independently per user. */
    @Test
    void checkRateLimit_differentUsers_trackedIndependently() {
        for (int i = 0; i < 5; i++) {
            rateLimitService.checkRateLimit("user1", 0);
        }

        // Different user should still be allowed
        assertDoesNotThrow(() -> rateLimitService.checkRateLimit("user2", 0));
    }

    @Test
    void checkAiRateLimit_allowsUpToTwentyRequests() {
        for (int i = 0; i < 20; i++) {
            assertDoesNotThrow(() -> rateLimitService.checkAiRateLimit("user1"));
        }
    }

    @Test
    void checkAiRateLimit_throwsOnTwentyFirstRequest() {
        for (int i = 0; i < 20; i++) {
            rateLimitService.checkAiRateLimit("user1");
        }
        assertThrows(RateLimitException.class, () -> rateLimitService.checkAiRateLimit("user1"));
    }

    @Test
    void reset_clearsAllLimits() {
        for (int i = 0; i < 5; i++) {
            rateLimitService.checkRateLimit("user1", 0);
        }
        rateLimitService.reset();
        assertDoesNotThrow(() -> rateLimitService.checkRateLimit("user1", 0));
    }

    /** The site-wide daily cap applies across different users. */
    @Test
    void checkAiRateLimit_dailyCapAppliesAcrossUsers() {
        rateLimitService.setAiDailyLimit(3);
        rateLimitService.checkAiRateLimit("user1");
        rateLimitService.checkAiRateLimit("user2");
        rateLimitService.checkAiRateLimit("user3");
        RateLimitException ex = assertThrows(RateLimitException.class,
                () -> rateLimitService.checkAiRateLimit("user4"));
        assertTrue(ex.getMessage().contains("daily limit"));
    }

    /** A request rejected by the per-user limit doesn't use up the daily cap. */
    @Test
    void checkAiRateLimit_perUserRejectionDoesNotCountTowardDailyCap() {
        rateLimitService.setAiDailyLimit(21);
        for (int i = 0; i < 20; i++) {
            rateLimitService.checkAiRateLimit("user1");
        }
        assertThrows(RateLimitException.class, () -> rateLimitService.checkAiRateLimit("user1"));
        assertDoesNotThrow(() -> rateLimitService.checkAiRateLimit("user2"));
    }

    @Test
    void reset_clearsDailyAiCount() {
        rateLimitService.setAiDailyLimit(1);
        rateLimitService.checkAiRateLimit("user1");
        rateLimitService.reset();
        assertDoesNotThrow(() -> rateLimitService.checkAiRateLimit("user2"));
    }

    @Test
    void evictStaleEntries_doesNotThrow() {
        rateLimitService.checkRateLimit("user1", 0);
        rateLimitService.checkAiRateLimit("user1");
        assertDoesNotThrow(() -> rateLimitService.evictStaleEntries());
    }

    /** Verify feedback allows five messages per IP per hour, then blocks, per IP. */
    @Test
    void checkFeedbackRateLimit_fivePerIp() {
        for (int i = 0; i < 5; i++) {
            assertDoesNotThrow(() -> rateLimitService.checkFeedbackRateLimit("1.2.3.4"));
        }
        assertThrows(RateLimitException.class, () -> rateLimitService.checkFeedbackRateLimit("1.2.3.4"));
        assertDoesNotThrow(() -> rateLimitService.checkFeedbackRateLimit("5.6.7.8"));

        rateLimitService.reset();
        assertDoesNotThrow(() -> rateLimitService.checkFeedbackRateLimit("1.2.3.4"));
    }
}
