package com.tfdsimoes.subscription.email;

import com.tfdsimoes.subscription.common.events.WinnerNotificationRequestedV1;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Logs a delivery confirmation in place of connecting to an email provider. */
@Component
public class WinnerNotificationDelivery {

    private static final Logger LOGGER = LoggerFactory.getLogger(WinnerNotificationDelivery.class);

    public void deliver(WinnerNotificationRequestedV1 event) {
        LOGGER.info("Winner notification delivered: eventId={}, winnerId={}, recipientEmail={}",
                event.eventId(), event.winnerId(), event.recipientEmail());
    }
}
