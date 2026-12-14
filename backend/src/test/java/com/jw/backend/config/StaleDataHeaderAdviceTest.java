package com.jw.backend.config;

import com.jw.backend.service.StaleData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.junit.jupiter.api.Assertions.*;

class StaleDataHeaderAdviceTest {

    private final StaleDataHeaderAdvice advice = new StaleDataHeaderAdvice();
    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private final MockHttpServletResponse servletResponse = new MockHttpServletResponse();

    @BeforeEach
    void bindRequest() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void unbindRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    private Object write(Object body) throws Exception {
        ServletServerHttpResponse response = new ServletServerHttpResponse(servletResponse);
        Object result = advice.beforeBodyWrite(body, null, MediaType.APPLICATION_JSON, null,
                new ServletServerHttpRequest(request), response);
        response.flush();
        return result;
    }

    @Test
    void staleResponse_getsHeaderWithOldestFetchTime() throws Exception {
        StaleData.record(1_700_000_000_000L);

        assertEquals("body", write("body"));
        assertEquals("1700000000000", servletResponse.getHeader(StaleData.HEADER));
    }

    @Test
    void freshResponse_hasNoHeader() throws Exception {
        assertEquals("body", write("body"));
        assertNull(servletResponse.getHeader(StaleData.HEADER));
    }
}
