package com.shramii.controller;

import com.shramii.config.JwtProperties;
import com.shramii.dto.AssignOrderRequest;
import com.shramii.entity.Role;
import com.shramii.entity.User;
import com.shramii.security.JwtService;
import com.shramii.support.BaseIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RoleAccessIntegrationTest extends BaseIntegrationTest {

    @Test
    void customerCallingAssignOrderReceives403ErrorJson() throws Exception {
        User customer = saveUser("Customer", "customer@test.com", Role.CUSTOMER);
        AssignOrderRequest body = new AssignOrderRequest(99L);

        mockMvc.perform(patch("/orders/1/assign")
                        .header("Authorization", bearerFor(customer))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"))
                .andExpect(jsonPath("$.message").value("Access denied"))
                .andExpect(jsonPath("$.path").value("/orders/1/assign"));
    }

    @Test
    void customerCallingAdminAgentsReceives403ErrorJson() throws Exception {
        User customer = saveUser("Customer", "customer@test.com", Role.CUSTOMER);

        mockMvc.perform(get("/admin/agents")
                        .header("Authorization", bearerFor(customer)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.path").value("/admin/agents"));
    }

    @Test
    void requestWithoutTokenReceives401ErrorJson() throws Exception {
        mockMvc.perform(get("/orders"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Authentication is required"))
                .andExpect(jsonPath("$.path").value("/orders"));
    }

    @Test
    void garbageTokenReceives401ErrorJson() throws Exception {
        mockMvc.perform(get("/orders")
                        .header("Authorization", "Bearer not.a.valid.token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.path").value("/orders"));
    }

    @Test
    void expiredTokenReceives401ErrorJson() throws Exception {
        User customer = saveUser("Customer", "customer@test.com", Role.CUSTOMER);
        JwtService expiredJwtService = new JwtService(
                new JwtProperties("integration-test-secret-key-at-least-32-chars", -1_000)
        );
        String expiredToken = expiredJwtService.generateToken(customer);

        mockMvc.perform(get("/orders")
                        .header("Authorization", "Bearer " + expiredToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.path").value("/orders"));
    }
}
