package com.jw.backend.controller;

import com.jw.backend.service.FeedbackService;
import com.jw.backend.service.SubscriptionService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CheckoutControllerTest {

    private final SubscriptionService subscriptionService = mock(SubscriptionService.class);
    private final FeedbackService feedbackService = mock(FeedbackService.class);
    private final CheckoutController controller = new CheckoutController(subscriptionService, feedbackService);

    @Test
    void rejectsLoggedOutUsers() {
        assertEquals(HttpStatus.UNAUTHORIZED, controller.createCheckoutSession(null).getStatusCode());
    }

    @Test
    void onlyAdminsCanCheckOutWhilePROIsInTesting() {
        Principal user = () -> "someone";
        when(feedbackService.isAdmin("someone")).thenReturn(false);

        assertEquals(HttpStatus.FORBIDDEN, controller.createCheckoutSession(user).getStatusCode());
        verifyNoInteractions(subscriptionService);
    }
}
