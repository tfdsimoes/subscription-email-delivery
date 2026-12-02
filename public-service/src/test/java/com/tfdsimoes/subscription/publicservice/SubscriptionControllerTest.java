package com.tfdsimoes.subscription.publicservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tfdsimoes.subscription.common.events.PublicSubscriptionCreatedV1;
import com.tfdsimoes.subscription.common.redis.RedisStreamEventSerializer;
import com.tfdsimoes.subscription.common.redis.RedisStreamNames;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class SubscriptionControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RedisStreamEventSerializer eventSerializer;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private StringRedisTemplate redisTemplate;

    @SuppressWarnings("unchecked")
    private final StreamOperations<String, Object, Object> streamOperations = mock(StreamOperations.class);

    @BeforeEach
    void setUp() {
        when(redisTemplate.opsForStream()).thenReturn(streamOperations);
        when(streamOperations.add(eq(RedisStreamNames.PUBLIC_SUBSCRIPTIONS), anyMap()))
                .thenReturn(RecordId.of("1-0"));
    }

    @Test
    void acceptsValidEmailOnlyAfterPublishingSubscriptionEvent() throws Exception {
        MvcResult result = mockMvc.perform(post("/subscriptions")
                        .contentType("application/json")
                        .content("""
                                {"email":"reader@example.com"}
                                """))
                .andExpect(status().isAccepted())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(jsonPath("$.subscriptionId").isNotEmpty())
                .andReturn();

        String subscriptionId = objectMapper.readTree(result.getResponse().getContentAsString())
                .get("subscriptionId").asString();
        @SuppressWarnings("unchecked")
        var payloadCaptor = org.mockito.ArgumentCaptor.forClass(Map.class);
        verify(streamOperations).add(eq(RedisStreamNames.PUBLIC_SUBSCRIPTIONS), payloadCaptor.capture());
        String serializedEvent = (String) payloadCaptor.getValue().get("payload");
        assertThat(serializedEvent).isNotBlank();
        var event = eventSerializer.deserialize(serializedEvent.getBytes(StandardCharsets.UTF_8),
                PublicSubscriptionCreatedV1.class);
        assertThat(event.subscriptionId()).isEqualTo(subscriptionId);
        assertThat(event.email()).isEqualTo("reader@example.com");
        assertThat(event.eventId()).isNotNull();
        assertThat(event.occurredAt()).isNotNull();
    }

    @Test
    void rejectsInvalidAndMissingEmailWithProblemDetails() throws Exception {
        mockMvc.perform(post("/subscriptions")
                        .contentType("application/json")
                        .content("""
                                {"email":"not-an-email"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.code").value("invalid_email"));

        mockMvc.perform(post("/subscriptions")
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.code").value("invalid_email"));
    }

    @Test
    void reportsRedisPublishFailureInsteadOfAcceptingRequest() throws Exception {
        doThrow(new RedisConnectionFailureException("Redis unavailable"))
                .when(streamOperations).add(eq(RedisStreamNames.PUBLIC_SUBSCRIPTIONS), anyMap());

        mockMvc.perform(post("/subscriptions")
                        .contentType("application/json")
                        .content("""
                                {"email":"reader@example.com"}
                                """))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.code").value("subscription_queue_unavailable"));
    }

    @Test
    void reportsNullRedisRecordIdInsteadOfAcceptingRequest() throws Exception {
        when(streamOperations.add(eq(RedisStreamNames.PUBLIC_SUBSCRIPTIONS), anyMap())).thenReturn(null);

        mockMvc.perform(post("/subscriptions")
                        .contentType("application/json")
                        .content("""
                                {"email":"reader@example.com"}
                                """))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.code").value("subscription_queue_unavailable"));
    }

    @Test
    void rejectsMalformedJsonAndUnsupportedContentType() throws Exception {
        mockMvc.perform(post("/subscriptions")
                        .contentType("application/json")
                        .content("{"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/subscriptions")
                        .contentType("text/plain")
                        .content("{\"email\":\"reader@example.com\"}"))
                .andExpect(status().isUnsupportedMediaType());
    }
}