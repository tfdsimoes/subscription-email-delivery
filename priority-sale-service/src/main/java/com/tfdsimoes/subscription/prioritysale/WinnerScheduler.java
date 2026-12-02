package com.tfdsimoes.subscription.prioritysale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class WinnerScheduler {

    private static final Logger LOGGER = LoggerFactory.getLogger(WinnerScheduler.class);
    private final PriorityQueueRepository priorityQueueRepository;

    WinnerScheduler(PriorityQueueRepository priorityQueueRepository) {
        this.priorityQueueRepository = priorityQueueRepository;
    }

    @Scheduled(fixedDelayString = "${priority-sale.poll-delay-ms:1000}")
    void selectWinner() {
        try {
            if (priorityQueueRepository.selectWinnerForCurrentMinute()) {
                LOGGER.info("Selected and published the priority-sale winner for the current minute");
            }
        } catch (RuntimeException exception) {
            LOGGER.error("Unable to select a priority-sale winner; the next poll will retry", exception);
        }
    }
}
