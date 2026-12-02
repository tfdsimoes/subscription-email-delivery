package com.tfdsimoes.subscription.prioritysale;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tfdsimoes.subscription.common.events.PublicSubscriptionCreatedV1;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

class SubscriptionEventProcessorTest {

    private final LoyaltyProfileClient loyaltyClient = mock(LoyaltyProfileClient.class);
    private final PriorityQueueRepository queueRepository = mock(PriorityQueueRepository.class);
    private final SubscriptionEventProcessor processor =
            new SubscriptionEventProcessor(loyaltyClient, queueRepository);

    @Test
    void failedLoyaltyLookupPropagatesSoTheStreamRecordCanBeRetried() {
        PublicSubscriptionCreatedV1 event = event();
        when(loyaltyClient.getProfile(event.email())).thenThrow(new ResourceAccessException("offline"));

        assertThatThrownBy(() -> processor.process(event))
                .isInstanceOf(ResourceAccessException.class);
        verify(queueRepository, never()).enqueue(anyString(), any(PriorityQueueEntry.class));
    }

    @Test
    void successfulLookupAddsSubscriptionToQueueUsingLoyaltyRankingData() {
        PublicSubscriptionCreatedV1 event = event();
        Instant registrationDate = Instant.parse("2024-01-01T00:00:00Z");
        when(loyaltyClient.getProfile(event.email()))
                .thenReturn(new LoyaltyProfile(event.email(), 12, registrationDate));

        processor.process(event);

        verify(queueRepository).enqueue(
                event.eventId().toString(),
                new PriorityQueueEntry(event.subscriptionId(), event.email(), 12, registrationDate));
    }

    @Test
    void alreadyEnqueuedEventSkipsTheLoyaltyLookupOnRetry() {
        PublicSubscriptionCreatedV1 event = event();
        when(queueRepository.wasEnqueued(event.eventId().toString(), event.subscriptionId())).thenReturn(true);

        processor.process(event);

        verify(loyaltyClient, never()).getProfile(event.email());
        verify(queueRepository, never()).enqueue(anyString(), any(PriorityQueueEntry.class));
    }

    private static PublicSubscriptionCreatedV1 event() {
        return new PublicSubscriptionCreatedV1(
                UUID.fromString("123e4567-e89b-12d3-a456-426614174000"),
                Instant.parse("2024-01-02T00:00:00Z"),
                "subscription-1",
                "person@example.com");
    }
}
