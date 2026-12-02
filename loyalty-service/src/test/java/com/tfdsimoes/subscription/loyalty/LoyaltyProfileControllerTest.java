package com.tfdsimoes.subscription.loyalty;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "security.api-key=test-api-key")
@AutoConfigureMockMvc
class LoyaltyProfileControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void returnsGeneratedProfileForValidEmail() throws Exception {
        mockMvc.perform(post("/internal/loyalty/profile")
                        .header("X-Api-Key", "test-api-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"emailAddress":"reader@example.com"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.emailAddress").value("reader@example.com"))
                .andExpect(jsonPath("$.points").isNumber())
                .andExpect(jsonPath("$.registrationDate").isString())
                .andExpect(jsonPath("$.registrationDate").value(org.hamcrest.Matchers.endsWith("Z")));
    }

    @Test
    void rejectsInvalidOrMissingEmailAddress() throws Exception {
        mockMvc.perform(post("/internal/loyalty/profile")
                        .header("X-Api-Key", "test-api-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"emailAddress":"not-an-email"}
                                """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/internal/loyalty/profile")
                        .header("X-Api-Key", "test-api-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsMissingOrInvalidApiKey() throws Exception {
        mockMvc.perform(post("/internal/loyalty/profile")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"emailAddress":"reader@example.com"}
                                """))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/internal/loyalty/profile")
                        .header("X-Api-Key", "incorrect")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"emailAddress":"reader@example.com"}
                                """))
                .andExpect(status().isUnauthorized());
    }
}
