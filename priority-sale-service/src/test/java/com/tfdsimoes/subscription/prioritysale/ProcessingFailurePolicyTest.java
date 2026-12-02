package com.tfdsimoes.subscription.prioritysale;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

class ProcessingFailurePolicyTest {

    @Test
    void retriesTransientFailuresUntilTheConfiguredAttemptLimit() {
        var failure = new ResourceAccessException("loyalty service unavailable");

        assertThat(ProcessingFailurePolicy.shouldDeadLetter(failure, 1, 3)).isFalse();
        assertThat(ProcessingFailurePolicy.shouldDeadLetter(failure, 2, 3)).isFalse();
        assertThat(ProcessingFailurePolicy.shouldDeadLetter(failure, 3, 3)).isTrue();
    }

    @Test
    void immediatelyDeadLettersTerminalClientErrors() {
        var failure = new HttpClientErrorException(HttpStatus.BAD_REQUEST);

        assertThat(ProcessingFailurePolicy.shouldDeadLetter(failure, 1, 5)).isTrue();
    }

    @Test
    void immediatelyDeadLettersNotFoundResponses() {
        var failure = new HttpClientErrorException(HttpStatus.NOT_FOUND);

        assertThat(ProcessingFailurePolicy.shouldDeadLetter(failure, 1, 5)).isTrue();
    }

    @Test
    void retriesTimeoutAndRateLimitResponsesBeforeApplyingTheAttemptLimit() {
        var timeout = new HttpClientErrorException(HttpStatus.REQUEST_TIMEOUT);
        var rateLimited = new HttpClientErrorException(HttpStatus.TOO_MANY_REQUESTS);

        assertThat(ProcessingFailurePolicy.shouldDeadLetter(timeout, 1, 3)).isFalse();
        assertThat(ProcessingFailurePolicy.shouldDeadLetter(rateLimited, 1, 3)).isFalse();
        assertThat(ProcessingFailurePolicy.shouldDeadLetter(rateLimited, 3, 3)).isTrue();
    }
}
