package com.tfdsimoes.subscription.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;

class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void convertsApiErrorsToProblemDetails() {
        HttpServletRequest request = new MockHttpServletRequest("POST", "/subscriptions");
        var exception = new ApiException(HttpStatus.CONFLICT, "duplicate_subscription", "Conflict",
                "A subscription already exists");

        var problem = handler.handleApiException(exception, request);

        assertThat(problem.getStatus()).isEqualTo(409);
        assertThat(problem.getType().toString()).isEqualTo("about:blank");
        assertThat(problem.getTitle()).isEqualTo("Conflict");
        assertThat(problem.getDetail()).isEqualTo("A subscription already exists");
        assertThat(problem.getInstance().toString()).isEqualTo("/subscriptions");
        assertThat(problem.getProperties()).containsEntry("code", "duplicate_subscription");
    }
}
