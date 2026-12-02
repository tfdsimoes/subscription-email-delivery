package com.tfdsimoes.subscription.common.web;

import java.util.Objects;
import org.springframework.http.HttpStatus;

/** An expected API error that is rendered using the shared Problem Details convention. */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final String title;

    public ApiException(HttpStatus status, String code, String title, String detail) {
        super(requireText(detail, "detail"));
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.code = requireText(code, "code");
        this.title = requireText(title, "title");
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    public String getTitle() {
        return title;
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
