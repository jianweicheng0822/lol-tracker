package com.jw.backend.controller;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.jw.backend.service.SubscriptionService;
import com.stripe.Stripe;
import com.stripe.model.Event;
import com.stripe.model.EventDataObjectDeserializer;
import com.stripe.model.Invoice;
import com.stripe.model.StripeObject;
import com.stripe.model.Subscription;
import com.stripe.model.checkout.Session;
import com.stripe.net.Webhook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Optional;

@RestController
@RequestMapping("/api/stripe")
public class StripeWebhookController {

    private static final Logger log = LoggerFactory.getLogger(StripeWebhookController.class);

    private final SubscriptionService subscriptionService;
    private final ObjectMapper objectMapper;

    @Value("${stripe.webhook-secret:}")
    private String webhookSecret;

    public StripeWebhookController(SubscriptionService subscriptionService, ObjectMapper objectMapper) {
        this.subscriptionService = subscriptionService;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/webhook")
    public ResponseEntity<String> handleWebhook(
            @RequestBody String payload,
            @RequestHeader("Stripe-Signature") String sigHeader) {

        if (webhookSecret.isBlank()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body("Webhooks not configured");
        }

        Event event;
        try {
            event = Webhook.constructEvent(payload, sigHeader, webhookSecret);
        } catch (Exception e) {
            log.warn("Stripe webhook signature verification failed: {}", e.getMessage());
            return ResponseEntity.badRequest().body("Invalid signature");
        }

        try {
            handleEvent(event);
        } catch (Exception e) {
            log.error("Error processing Stripe event {}: {}", event.getId(), e.getMessage());
        }

        // Always return 200 to Stripe to prevent retries
        return ResponseEntity.ok("ok");
    }

    private void handleEvent(Event event) {
        switch (event.getType()) {
            case "checkout.session.completed" -> {
                if (dataObject(event) instanceof Session session && session.getSubscription() != null) {
                    subscriptionService.activateSubscription(
                            session.getCustomer(),
                            session.getSubscription());
                    log.info("Subscription activated for customer {}", session.getCustomer());
                }
            }
            case "customer.subscription.updated" -> {
                if (dataObject(event) instanceof Subscription sub) {
                    subscriptionService.updateSubscriptionStatus(sub.getId(), sub.getStatus());
                    log.info("Subscription {} updated to status {}", sub.getId(), sub.getStatus());
                }
            }
            case "customer.subscription.deleted" -> {
                if (dataObject(event) instanceof Subscription sub) {
                    subscriptionService.cancelSubscription(sub.getId());
                    log.info("Subscription {} cancelled", sub.getId());
                }
            }
            case "invoice.payment_failed" -> {
                String subId = invoiceSubscriptionId(event);
                if (subId != null) {
                    subscriptionService.updateSubscriptionStatus(subId, "past_due");
                    log.info("Subscription {} marked past_due due to payment failure", subId);
                } else {
                    log.warn("Could not find the subscription in invoice event {}", event.getId());
                }
            }
            default -> log.debug("Unhandled Stripe event type: {}", event.getType());
        }
    }

    /**
     * The event's object. Stripe formats webhook events with the API version set on the webhook
     * endpoint, and the SDK only deserializes events of the version it is pinned to: for any other
     * version {@code getObject()} is empty, and the event would be silently ignored. The fields used
     * here exist in both shapes, so fall back to deserializing anyway, and log the mismatch so the
     * endpoint can be moved to {@link Stripe#API_VERSION}.
     */
    private StripeObject dataObject(Event event) {
        EventDataObjectDeserializer data = event.getDataObjectDeserializer();
        Optional<StripeObject> object = data.getObject();
        if (object.isPresent()) {
            return object.get();
        }
        log.warn("Stripe event {} has API version {}, the SDK expects {}; update the webhook endpoint's"
                + " API version in the Stripe dashboard", event.getId(), event.getApiVersion(), Stripe.API_VERSION);
        try {
            return data.deserializeUnsafe();
        } catch (Exception e) {
            log.error("Could not read Stripe event {}: {}", event.getId(), e.getMessage());
            return null;
        }
    }

    /**
     * The invoice's subscription id: {@code parent.subscription_details.subscription} since API
     * version 2025-03-31, a top-level {@code subscription} field before that.
     */
    private String invoiceSubscriptionId(Event event) {
        if (dataObject(event) instanceof Invoice invoice
                && invoice.getParent() != null
                && invoice.getParent().getSubscriptionDetails() != null
                && invoice.getParent().getSubscriptionDetails().getSubscription() != null) {
            return invoice.getParent().getSubscriptionDetails().getSubscription();
        }
        try {
            JsonNode legacy = objectMapper.readTree(event.getDataObjectDeserializer().getRawJson())
                    .path("subscription");
            return legacy.isString() ? legacy.asString() : null;
        } catch (Exception e) {
            return null;
        }
    }
}
