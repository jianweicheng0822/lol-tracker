/**
 * @file RateLimitService.java
 * @description Service implementing sliding-window rate limiting for API requests.
 * @module backend.service
 */
package com.jw.backend.service;

import com.jw.backend.exception.RateLimitException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Enforce per-user rate limits using an in-memory sliding time window.
 *
 * <p>Free-tier users are limited to a fixed number of requests per minute.
 * PRO-tier users bypass rate limiting entirely. The in-memory approach is
 * suitable for single-instance deployments; a distributed cache (e.g., Redis)
 * would be needed for horizontal scaling.</p>
 */
@Service
public class RateLimitService {

    private static final int FREE_MAX_REQUESTS = 5;
    private static final long WINDOW_MS = 60_000;

    private static final int AI_MAX_REQUESTS = 20;
    private static final long AI_WINDOW_MS = 3_600_000;

    private static final int FEEDBACK_MAX_REQUESTS = 5;
    private static final long FEEDBACK_WINDOW_MS = 3_600_000;

    // Cap on AI calls across all users per UTC day. PRO is free while Stripe runs in test mode, so
    // per-user limits alone don't bound the OpenAI bill (anyone can make many PRO accounts).
    @Value("${ai.daily-limit:300}")
    private int aiDailyLimit = 300;
    private LocalDate aiDay = LocalDate.now(ZoneOffset.UTC);
    private int aiCallsToday = 0;

    private static final int ROAST_MAX_REQUESTS = 10;
    private static final long ROAST_WINDOW_MS = 3_600_000;

    // Cap on new "who threw?" verdicts per UTC day. That button is open to everyone, so this is
    // what bounds its OpenAI cost; stored verdicts don't count.
    @Value("${roast.daily-limit:100}")
    private int roastDailyLimit = 100;
    private LocalDate roastDay = LocalDate.now(ZoneOffset.UTC);
    private int roastsToday = 0;

    private final ConcurrentHashMap<String, List<Long>> roastLog = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, List<Long>> requestLog = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, List<Long>> aiRequestLog = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, List<Long>> feedbackLog = new ConcurrentHashMap<>();

    /**
     * Verify the user has not exceeded their rate limit within the current window.
     *
     * <p>PRO-tier users (tier == 1) are exempt from rate limiting. For free-tier
     * users, expired timestamps are purged before checking the count against the limit.</p>
     *
     * @param userIdentifier unique key for the user (username or "anon-{puuid}")
     * @param tier           the user's subscription tier (0 = free, 1 = PRO)
     * @throws RateLimitException if the free-tier user exceeds the allowed request count
     */
    public void checkRateLimit(String userIdentifier, int tier) {
        if (tier == 1) return;

        long now = System.currentTimeMillis();
        long windowStart = now - WINDOW_MS;

        List<Long> timestamps = requestLog.computeIfAbsent(userIdentifier, k -> new CopyOnWriteArrayList<>());

        timestamps.removeIf(t -> t < windowStart);

        if (timestamps.size() >= FREE_MAX_REQUESTS) {
            throw new RateLimitException("Rate limit exceeded. FREE users are limited to " + FREE_MAX_REQUESTS + " requests per minute.");
        }

        timestamps.add(now);
    }

    /**
     * Verify the user has not exceeded the AI endpoint rate limit (20 requests per hour).
     *
     * @param userIdentifier unique key for the user (username)
     * @throws RateLimitException if the user exceeds the allowed AI request count
     */
    public void checkAiRateLimit(String userIdentifier) {
        long now = System.currentTimeMillis();
        long windowStart = now - AI_WINDOW_MS;

        List<Long> timestamps = aiRequestLog.computeIfAbsent(userIdentifier, k -> new CopyOnWriteArrayList<>());

        timestamps.removeIf(t -> t < windowStart);

        if (timestamps.size() >= AI_MAX_REQUESTS) {
            throw new RateLimitException("AI rate limit exceeded. Limited to " + AI_MAX_REQUESTS + " requests per hour.");
        }

        reserveDailyAiCall();
        timestamps.add(now);
    }

    /**
     * Verify a client has not sent more than 5 feedback messages in the past hour.
     *
     * @param clientIp the sender's IP address
     * @throws RateLimitException if the limit is exceeded
     */
    public void checkFeedbackRateLimit(String clientIp) {
        long now = System.currentTimeMillis();
        List<Long> timestamps = feedbackLog.computeIfAbsent(clientIp, k -> new CopyOnWriteArrayList<>());
        timestamps.removeIf(t -> t < now - FEEDBACK_WINDOW_MS);
        if (timestamps.size() >= FEEDBACK_MAX_REQUESTS) {
            throw new RateLimitException("You've sent a lot of feedback recently. Please try again in an hour.");
        }
        timestamps.add(now);
    }

    /**
     * Reserve one new AI verdict: at most 10 per IP per hour, and the daily cap across the site.
     *
     * @return false when a limit is reached; the caller then uses the rule-based verdict
     */
    public synchronized boolean tryReserveRoast(String clientIp) {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        if (!today.equals(roastDay)) {
            roastDay = today;
            roastsToday = 0;
        }
        long now = System.currentTimeMillis();
        List<Long> timestamps = roastLog.computeIfAbsent(clientIp, k -> new CopyOnWriteArrayList<>());
        timestamps.removeIf(t -> t < now - ROAST_WINDOW_MS);
        if (roastsToday >= roastDailyLimit || timestamps.size() >= ROAST_MAX_REQUESTS) return false;
        roastsToday++;
        timestamps.add(now);
        return true;
    }

    void setRoastDailyLimit(int roastDailyLimit) {
        this.roastDailyLimit = roastDailyLimit;
    }

    /** Count one AI call against the site-wide daily cap. */
    private synchronized void reserveDailyAiCall() {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        if (!today.equals(aiDay)) {
            aiDay = today;
            aiCallsToday = 0;
        }
        if (aiCallsToday >= aiDailyLimit) {
            throw new RateLimitException("AI analysis has reached its daily limit. Please try again tomorrow.");
        }
        aiCallsToday++;
    }

    void setAiDailyLimit(int aiDailyLimit) {
        this.aiDailyLimit = aiDailyLimit;
    }

    public void reset() {
        requestLog.clear();
        aiRequestLog.clear();
        feedbackLog.clear();
        roastLog.clear();
        synchronized (this) {
            roastsToday = 0;
            aiCallsToday = 0;
        }
    }

    @Scheduled(fixedRate = 60000)
    void evictStaleEntries() {
        long now = System.currentTimeMillis();
        evictFrom(requestLog, now - WINDOW_MS);
        evictFrom(aiRequestLog, now - AI_WINDOW_MS);
        evictFrom(feedbackLog, now - FEEDBACK_WINDOW_MS);
        evictFrom(roastLog, now - ROAST_WINDOW_MS);
    }

    private void evictFrom(ConcurrentHashMap<String, List<Long>> log, long cutoff) {
        log.forEach((key, timestamps) -> {
            timestamps.removeIf(t -> t < cutoff);
            if (timestamps.isEmpty()) {
                log.remove(key);
            }
        });
    }
}
