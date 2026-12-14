package com.jw.backend.service;

import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * Remembers, for the current HTTP request, that some Riot data in the response came from the
 * fallback copy instead of a fresh call (Riot budget used up, or Riot failing), and how old the
 * oldest such piece is. {@link com.jw.backend.config.StaleDataHeaderAdvice} turns it into the
 * {@value #HEADER} response header so the page can say "some data is from N minutes ago".
 *
 * <p>Outside a request thread (schedulers, the match-detail pool) recording does nothing.</p>
 */
public final class StaleData {

    /** Epoch milliseconds when the oldest fallback data in this response was fetched from Riot. */
    public static final String HEADER = "X-Data-Stale-Since";

    private static final String ATTRIBUTE = StaleData.class.getName() + ".since";

    private StaleData() {}

    /** Note that data fetched from Riot at {@code fetchedAtMs} was served in this request. */
    public static void record(long fetchedAtMs) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes == null) return;
        Object current = attributes.getAttribute(ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        if (!(current instanceof Long since) || fetchedAtMs < since) {
            attributes.setAttribute(ATTRIBUTE, fetchedAtMs, RequestAttributes.SCOPE_REQUEST);
        }
    }

    /** The oldest fallback fetch time recorded in this request, or null if all data was fresh. */
    public static Long since() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes == null) return null;
        return attributes.getAttribute(ATTRIBUTE, RequestAttributes.SCOPE_REQUEST) instanceof Long since
                ? since : null;
    }
}
