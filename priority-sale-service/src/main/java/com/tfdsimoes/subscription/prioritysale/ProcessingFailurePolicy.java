package com.tfdsimoes.subscription.prioritysale;

import org.springframework.web.client.RestClientResponseException;

final class ProcessingFailurePolicy {

    private ProcessingFailurePolicy() {
    }

    static boolean shouldDeadLetter(Throwable failure, long deliveryAttempt, int maxAttempts) {
        if (isTerminalClientError(failure)) {
            return true;
        }
        return deliveryAttempt >= maxAttempts;
    }

    private static boolean isTerminalClientError(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof RestClientResponseException responseException) {
                int statusCode = responseException.getStatusCode().value();
                return responseException.getStatusCode().is4xxClientError()
                        && statusCode != 408
                        && statusCode != 429;
            }
        }
        return false;
    }
}
