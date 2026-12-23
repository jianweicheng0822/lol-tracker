package com.jw.backend.roast;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;

/** One call to OpenAI's Responses API. Kept apart from the agent so tests can script the model. */
@Component
public class ResponsesClient {

    private final RestClient client;
    private final ObjectMapper objectMapper;

    public ResponsesClient(@Value("${openai.api-key}") String apiKey, ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        JdkClientHttpRequestFactory http = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        http.setReadTimeout(Duration.ofSeconds(20));
        this.client = RestClient.builder().requestFactory(http).baseUrl("https://api.openai.com/v1/responses")
                .defaultHeader("Authorization", "Bearer " + apiKey).build();
    }

    public JsonNode create(Map<String, Object> request) {
        byte[] body = client.post().contentType(MediaType.APPLICATION_JSON)
                .body(objectMapper.writeValueAsBytes(request)).retrieve().body(byte[].class);
        return objectMapper.readTree(body);
    }
}
