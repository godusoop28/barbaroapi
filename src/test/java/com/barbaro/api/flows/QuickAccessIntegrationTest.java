package com.barbaro.api.flows;

import com.barbaro.api.support.IntegrationTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@TestPropertySource(properties = {"app.quick-access.enabled=true", "app.quick-access.email=admin@test.local"})
class QuickAccessIntegrationTest extends IntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    @Test
    void quickAccessLogsInAsConfiguredUser() throws Exception {
        mvc.perform(get("/api/v1/auth/quick-access")).andExpect(jsonPath("$.enabled").value(true));
        String body = mvc.perform(post("/api/v1/auth/quick-access")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode r = mapper.readTree(body);
        assertThat(r.get("user").get("email").asText()).isEqualTo("admin@test.local");
        mvc.perform(get("/api/v1/users").header("Authorization", "Bearer " + r.get("accessToken").asText()))
                .andExpect(status().isOk());
    }
}
