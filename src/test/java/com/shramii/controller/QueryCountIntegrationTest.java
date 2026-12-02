package com.shramii.controller;

import com.shramii.dto.LocationMessage;
import com.shramii.entity.Order;
import com.shramii.entity.OrderStatus;
import com.shramii.entity.Role;
import com.shramii.entity.User;
import com.shramii.repository.OrderRepository;
import com.shramii.repository.UserRepository;
import com.shramii.repository.mongo.LocationPingRepository;
import com.shramii.security.AuthenticatedUser;
import com.shramii.security.JwtService;
import com.shramii.service.LocationService;
import jakarta.persistence.EntityManagerFactory;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Slf4j
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:shramii_query_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.generate_statistics=true",
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration,org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration,org.springframework.boot.autoconfigure.data.mongo.MongoRepositoriesAutoConfiguration",
        "app.mongo.enabled=false",
        "app.jwt.secret=integration-test-secret-key-at-least-32-chars",
        "app.jwt.expiration-ms=3600000",
        "app.stripe.secret-key=sk_test_integration_test",
        "app.stripe.webhook-secret=whsec_test_integration_test",
        "app.stripe.currency=inr",
        "app.stripe.success-url=http://localhost:8081/payments/success?session_id={CHECKOUT_SESSION_ID}",
        "app.stripe.cancel-url=http://localhost:8081/payments/cancel"
})
class QueryCountIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private LocationService locationService;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @MockitoBean
    private LocationPingRepository locationPingRepository;

    private Statistics statistics;

    @BeforeEach
    void setUp() {
        orderRepository.deleteAll();
        userRepository.deleteAll();
        reset(locationPingRepository);
        statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
    }

    @Test
    void adminListOrdersCountsSqlStatements() throws Exception {
        User admin = saveUser("Admin", "admin@test.com", Role.ADMIN);
        for (int i = 0; i < 20; i++) {
            User customer = saveUser("Customer " + i, "cust" + i + "@test.com", Role.CUSTOMER);
            User agent = saveUser("Agent " + i, "agent" + i + "@test.com", Role.AGENT);
            saveAssignedOrder(customer, agent, "Address " + i, 1000L + i);
        }
        String token = jwtService.generateToken(admin);

        statistics.clear();
        mockMvc.perform(get("/orders?page=0&size=20")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(20));

        long sqlCount = statistics.getPrepareStatementCount();
        log.info("METRIC_ADMIN_ORDERS_SQL={}", sqlCount);
        assertThat(sqlCount).isEqualTo(2L);
    }

    @Test
    void agentListOrdersCountsSqlStatements() throws Exception {
        User agent = saveUser("Agent", "agent@test.com", Role.AGENT);
        for (int i = 0; i < 20; i++) {
            User customer = saveUser("Customer " + i, "cust" + i + "@test.com", Role.CUSTOMER);
            saveAssignedOrder(customer, agent, "Address " + i, 1000L + i);
        }
        String token = jwtService.generateToken(agent);

        statistics.clear();
        mockMvc.perform(get("/orders?page=0&size=20")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(20));

        long sqlCount = statistics.getPrepareStatementCount();
        log.info("METRIC_AGENT_ORDERS_SQL={}", sqlCount);
        assertThat(sqlCount).isEqualTo(2L);
    }

    @Test
    void identicalLocationPingsCountMongoWrites() {
        User customer = saveUser("Customer", "cust@test.com", Role.CUSTOMER);
        User agent = saveUser("Agent", "agent@test.com", Role.AGENT);
        Order order = saveAssignedOrder(customer, agent, "123 Main St", 2500L);
        AuthenticatedUser principal = new AuthenticatedUser(agent.getId(), agent.getEmail(), Role.AGENT);
        LocationMessage ping = new LocationMessage(order.getId(), 12.9716, 77.5946);

        for (int i = 0; i < 10; i++) {
            locationService.processLocationPing(ping, principal);
        }

        verify(locationPingRepository, times(1)).save(any());
    }

    private User saveUser(String name, String email, Role role) {
        User user = new User();
        user.setName(name);
        user.setEmail(email);
        user.setPasswordHash("hashed");
        user.setRole(role);
        return userRepository.save(user);
    }

    private Order saveAssignedOrder(User customer, User agent, String address, long amount) {
        Order order = new Order();
        order.setCustomer(customer);
        order.setAgent(agent);
        order.setDeliveryAddress(address);
        order.setAmountInPaise(amount);
        order.setStatus(OrderStatus.ASSIGNED);
        return orderRepository.save(order);
    }
}
