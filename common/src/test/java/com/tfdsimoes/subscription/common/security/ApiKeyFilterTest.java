package com.tfdsimoes.subscription.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class ApiKeyFilterTest {

    private final ApiKeyFilter filter = new ApiKeyFilter("secret");

    @Test
    void rejectsMissingKeyWithProblemDetails() throws Exception {
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(new MockHttpServletRequest("GET", "/x"), response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(response.getContentAsString()).contains("\"status\":401", "Missing or invalid API key");
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void rejectsBlankKey() throws Exception {
        var request = new MockHttpServletRequest("GET", "/x");
        request.addHeader(ApiKeyFilter.HEADER, "  ");
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void rejectsWrongKey() throws Exception {
        var request = new MockHttpServletRequest("GET", "/x");
        request.addHeader(ApiKeyFilter.HEADER, "wrong");
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void acceptsValidKey() throws Exception {
        var request = new MockHttpServletRequest("GET", "/x");
        request.addHeader(ApiKeyFilter.HEADER, "secret");
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void allowsHealthAndNestedHealthEndpointsOnly() throws Exception {
        var healthResponse = new MockHttpServletResponse();
        var healthChain = new MockFilterChain();
        filter.doFilter(new MockHttpServletRequest("GET", "/actuator/health"), healthResponse, healthChain);

        var livenessResponse = new MockHttpServletResponse();
        var livenessChain = new MockFilterChain();
        filter.doFilter(new MockHttpServletRequest("GET", "/actuator/health/liveness"), livenessResponse,
                livenessChain);

        var healthCheckResponse = new MockHttpServletResponse();
        var healthCheckChain = new MockFilterChain();
        filter.doFilter(new MockHttpServletRequest("GET", "/actuator/healthcheck"), healthCheckResponse,
                healthCheckChain);

        assertThat(healthChain.getRequest()).isNotNull();
        assertThat(livenessChain.getRequest()).isNotNull();
        assertThat(healthCheckResponse.getStatus()).isEqualTo(401);
        assertThat(healthCheckChain.getRequest()).isNull();
    }

    @Test
    void rejectsBlankConfiguredKey() {
        assertThatThrownBy(() -> new ApiKeyFilter("  "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be blank");
    }
}
