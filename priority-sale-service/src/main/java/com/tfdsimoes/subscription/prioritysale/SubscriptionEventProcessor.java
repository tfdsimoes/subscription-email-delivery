package com.tfdsimoes.subscription.prioritysale;

import com.tfdsimoes.subscription.common.events.PublicSubscriptionCreatedV1;
import org.springframework.stereotype.Component;

@Component
class SubscriptionEventProcessor {

    private final LoyaltyProfileClient loyaltyProfileClient;
    private final PriorityQueueRepository priorityQueueRepository;

    SubscriptionEventProcessor(
            LoyaltyProfileClient loyaltyProfileClient,
            PriorityQueueRepository priorityQueueRepository) {
        this.loyaltyProfileClient = loyaltyProfileClient;
        this.priorityQueueRepository = priorityQueueRepository;
    }

    void process(PublicSubscriptionCreatedV1 event) {
        if (priorityQueueRepository.wasEnqueued(event.eventId().toString(), event.subscriptionId())) {
            return;
        }
        LoyaltyProfile profile = loyaltyProfileClient.getProfile(event.email());
        if (profile == null || profile.registrationDate() == null) {
            throw new IllegalStateException("Loyalty service returned an incomplete profile");
        }
        priorityQueueRepository.enqueue(
                event.eventId().toString(),
                new PriorityQueueEntry(
                        event.subscriptionId(),
                        event.email(),
                        profile.points(),
                        profile.registrationDate()));
    }
}
