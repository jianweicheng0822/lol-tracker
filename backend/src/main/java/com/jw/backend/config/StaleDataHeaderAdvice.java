package com.jw.backend.config;

import com.jw.backend.service.StaleData;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * Adds the {@value StaleData#HEADER} header to any API response that used fallback Riot data,
 * just before the body is written (headers can't change once it has been).
 */
@RestControllerAdvice
public class StaleDataHeaderAdvice implements ResponseBodyAdvice<Object> {

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType contentType,
                                  Class<? extends HttpMessageConverter<?>> converterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        Long since = StaleData.since();
        if (since != null) {
            response.getHeaders().set(StaleData.HEADER, Long.toString(since));
        }
        return body;
    }
}
