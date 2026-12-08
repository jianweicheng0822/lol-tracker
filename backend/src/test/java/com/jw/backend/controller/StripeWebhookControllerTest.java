package com.jw.backend.controller;

import com.jw.backend.service.SubscriptionService;
import com.stripe.Stripe;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Webhook events signed the way Stripe signs them. Each event type is sent in the API version the
 * SDK is pinned to and in the version this app's webhook endpoint was created with (2025-02-24),
 * because Stripe formats events with the endpoint's version, not the SDK's.
 */
class StripeWebhookControllerTest {

    private static final String SECRET = "whsec_test_secret";
    private static final String OLD_VERSION = "2025-02-24.acacia";

    private SubscriptionService subscriptionService;
    private StripeWebhookController controller;

    @BeforeEach
    void setUp() {
        subscriptionService = mock(SubscriptionService.class);
        controller = new StripeWebhookController(subscriptionService, JsonMapper.builder().build());
        ReflectionTestUtils.setField(controller, "webhookSecret", SECRET);
    }

    @ParameterizedTest
    @ValueSource(strings = {"current", OLD_VERSION})
    void checkoutCompleted_activatesTheSubscription(String version) throws Exception {
        String object = """
                {"id":"cs_1","object":"checkout.session","mode":"subscription",
                 "customer":"cus_1","subscription":"sub_1"}""";

        assertEquals(200, send(event("checkout.session.completed", version, object)).getStatusCode().value());
        verify(subscriptionService).activateSubscription("cus_1", "sub_1");
    }

    @ParameterizedTest
    @ValueSource(strings = {"current", OLD_VERSION})
    void subscriptionUpdated_setsTheStatus(String version) throws Exception {
        String object = """
                {"id":"sub_1","object":"subscription","status":"past_due","customer":"cus_1"}""";

        send(event("customer.subscription.updated", version, object));
        verify(subscriptionService).updateSubscriptionStatus("sub_1", "past_due");
    }

    @ParameterizedTest
    @ValueSource(strings = {"current", OLD_VERSION})
    void subscriptionDeleted_cancels(String version) throws Exception {
        String object = """
                {"id":"sub_1","object":"subscription","status":"canceled","customer":"cus_1"}""";

        send(event("customer.subscription.deleted", version, object));
        verify(subscriptionService).cancelSubscription("sub_1");
    }

    @Test
    void paymentFailed_currentShape_marksPastDue() throws Exception {
        // Since 2025-03-31 the subscription is under parent.subscription_details
        String object = """
                {"id":"in_1","object":"invoice","parent":{"type":"subscription_details",
                 "subscription_details":{"subscription":"sub_1"}}}""";

        send(event("invoice.payment_failed", "current", object));
        verify(subscriptionService).updateSubscriptionStatus("sub_1", "past_due");
    }

    @Test
    void paymentFailed_oldShape_marksPastDue() throws Exception {
        String object = """
                {"id":"in_1","object":"invoice","subscription":"sub_1"}""";

        send(event("invoice.payment_failed", OLD_VERSION, object));
        verify(subscriptionService).updateSubscriptionStatus("sub_1", "past_due");
    }

    @Test
    void paymentFailed_withoutASubscription_changesNothing() throws Exception {
        send(event("invoice.payment_failed", "current", """
                {"id":"in_1","object":"invoice"}"""));
        verifyNoInteractions(subscriptionService);
    }

    @Test
    void badSignature_isRejected() throws Exception {
        String payload = event("checkout.session.completed", "current", """
                {"id":"cs_1","object":"checkout.session","customer":"cus_1","subscription":"sub_1"}""");
        String header = "t=" + now() + ",v1=" + "0".repeat(64);

        assertEquals(400, controller.handleWebhook(payload, header).getStatusCode().value());
        verify(subscriptionService, never()).activateSubscription(anyString(), anyString());
    }

    @Test
    void notConfigured_returns503() {
        ReflectionTestUtils.setField(controller, "webhookSecret", "");

        assertEquals(503, controller.handleWebhook("{}", "t=1,v1=x").getStatusCode().value());
        verifyNoInteractions(subscriptionService);
    }

    @Test
    void unhandledEventType_isAcknowledged() throws Exception {
        String payload = event("customer.created", "current", """
                {"id":"cus_1","object":"customer"}""");

        assertEquals(200, send(payload).getStatusCode().value());
        verify(subscriptionService, never()).updateSubscriptionStatus(any(), any());
    }

    private ResponseEntity<String> send(String payload) throws Exception {
        long t = now();
        return controller.handleWebhook(payload, "t=" + t + ",v1=" + sign(t + "." + payload));
    }

    private static String event(String type, String version, String object) {
        String apiVersion = "current".equals(version) ? Stripe.API_VERSION : version;
        return """
                {"id":"evt_1","object":"event","api_version":"%s","created":%d,"type":"%s",
                 "data":{"object":%s}}""".formatted(apiVersion, now(), type, object);
    }

    private static long now() {
        return System.currentTimeMillis() / 1000;
    }

    private static String sign(String signedPayload) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(signedPayload.getBytes(StandardCharsets.UTF_8)));
    }
}
