package com.shramii.controller;

import com.shramii.dto.AssignOrderRequest;
import com.shramii.dto.UpdateOrderStatusRequest;
import com.shramii.entity.Order;
import com.shramii.entity.OrderStatus;
import com.shramii.entity.Role;
import com.shramii.entity.User;
import com.shramii.support.BaseIntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OrderAccessIntegrationTest extends BaseIntegrationTest {

    @Test
    void customerBCallingGetOrderOnCustomerAOrderReceives404() throws Exception {
        User customerA = saveUser("Alice", "alice@test.com", Role.CUSTOMER);
        User customerB = saveUser("Bob", "bob@test.com", Role.CUSTOMER);
        Order orderA = saveOrder(customerA, null, OrderStatus.CREATED, 1500L);

        mockMvc.perform(get("/orders/{id}", orderA.getId())
                        .header("Authorization", bearerFor(customerB)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void customerBListsOrdersAndSeesOnlyOwnOrders() throws Exception {
        User customerA = saveUser("Alice", "alice@test.com", Role.CUSTOMER);
        User customerB = saveUser("Bob", "bob@test.com", Role.CUSTOMER);
        saveOrder(customerA, null, OrderStatus.CREATED, 1500L);
        saveOrder(customerA, null, OrderStatus.PAID, 2500L);
        Order orderB = saveOrder(customerB, null, OrderStatus.CREATED, 3500L);

        mockMvc.perform(get("/orders")
                        .header("Authorization", bearerFor(customerB)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(orderB.getId()))
                .andExpect(jsonPath("$.content[0].customerId").value(customerB.getId()));
    }

    @Test
    void adminAssignsPaidOrderAndStatusBecomesAssigned() throws Exception {
        User admin = saveUser("Admin", "admin@test.com", Role.ADMIN);
        User customer = saveUser("Alice", "alice@test.com", Role.CUSTOMER);
        User agent = saveUser("Driver", "driver@test.com", Role.AGENT);
        Order order = saveOrder(customer, null, OrderStatus.PAID, 2000L);

        mockMvc.perform(patch("/orders/{id}/assign", order.getId())
                        .header("Authorization", bearerFor(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AssignOrderRequest(agent.getId()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ASSIGNED"))
                .andExpect(jsonPath("$.agentId").value(agent.getId()));

        Order reloaded = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(OrderStatus.ASSIGNED);
        assertThat(reloaded.getAgent().getId()).isEqualTo(agent.getId());
    }

    @Test
    void adminAssigningCreatedOrderReceives409AndLeavesOrderUnchanged() throws Exception {
        User admin = saveUser("Admin", "admin@test.com", Role.ADMIN);
        User customer = saveUser("Alice", "alice@test.com", Role.CUSTOMER);
        User agent = saveUser("Driver", "driver@test.com", Role.AGENT);
        Order order = saveOrder(customer, null, OrderStatus.CREATED, 2000L);

        mockMvc.perform(patch("/orders/{id}/assign", order.getId())
                        .header("Authorization", bearerFor(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AssignOrderRequest(agent.getId()))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        Order reloaded = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(OrderStatus.CREATED);
        assertThat(reloaded.getAgent()).isNull();
    }

    @Test
    void adminAssigningNonAgentUserReceives400AndLeavesOrderUnchanged() throws Exception {
        User admin = saveUser("Admin", "admin@test.com", Role.ADMIN);
        User customer = saveUser("Alice", "alice@test.com", Role.CUSTOMER);
        Order order = saveOrder(customer, null, OrderStatus.PAID, 2000L);

        mockMvc.perform(patch("/orders/{id}/assign", order.getId())
                        .header("Authorization", bearerFor(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AssignOrderRequest(customer.getId()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        Order reloaded = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(reloaded.getAgent()).isNull();
    }

    @Test
    void assignedAgentMarksOrderDelivered() throws Exception {
        User customer = saveUser("Alice", "alice@test.com", Role.CUSTOMER);
        User agent = saveUser("Driver", "driver@test.com", Role.AGENT);
        Order order = saveOrder(customer, agent, OrderStatus.ASSIGNED, 2000L);

        mockMvc.perform(patch("/orders/{id}/status", order.getId())
                        .header("Authorization", bearerFor(agent))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateOrderStatusRequest(OrderStatus.DELIVERED))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DELIVERED"));

        assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.DELIVERED);
    }

    @Test
    void differentAgentUpdatingOrderReceives404AndLeavesOrderAssigned() throws Exception {
        User customer = saveUser("Alice", "alice@test.com", Role.CUSTOMER);
        User assignedAgent = saveUser("Driver1", "driver1@test.com", Role.AGENT);
        User otherAgent = saveUser("Driver2", "driver2@test.com", Role.AGENT);
        Order order = saveOrder(customer, assignedAgent, OrderStatus.ASSIGNED, 2000L);

        mockMvc.perform(patch("/orders/{id}/status", order.getId())
                        .header("Authorization", bearerFor(otherAgent))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateOrderStatusRequest(OrderStatus.DELIVERED))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.ASSIGNED);
    }

    @Test
    void customerUpdatingOrderStatusReceives403AndLeavesOrderAssigned() throws Exception {
        User customer = saveUser("Alice", "alice@test.com", Role.CUSTOMER);
        User agent = saveUser("Driver", "driver@test.com", Role.AGENT);
        Order order = saveOrder(customer, agent, OrderStatus.ASSIGNED, 2000L);

        mockMvc.perform(patch("/orders/{id}/status", order.getId())
                        .header("Authorization", bearerFor(customer))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateOrderStatusRequest(OrderStatus.DELIVERED))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.ASSIGNED);
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"PAID", "CREATED"})
    void agentCannotSetPaidOrCreatedViaStatusEndpoint(OrderStatus forbiddenTarget) throws Exception {
        User customer = saveUser("Alice", "alice@test.com", Role.CUSTOMER);
        User agent = saveUser("Driver", "driver@test.com", Role.AGENT);
        Order order = saveOrder(customer, agent, OrderStatus.ASSIGNED, 2000L);

        mockMvc.perform(patch("/orders/{id}/status", order.getId())
                        .header("Authorization", bearerFor(agent))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateOrderStatusRequest(forbiddenTarget))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.ASSIGNED);
    }
}
