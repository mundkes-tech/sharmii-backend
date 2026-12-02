package com.shramii.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shramii.entity.Order;
import com.shramii.entity.OrderStatus;
import com.shramii.entity.Payment;
import com.shramii.entity.PaymentStatus;
import com.shramii.entity.Role;
import com.shramii.entity.User;
import com.shramii.repository.OrderRepository;
import com.shramii.repository.PaymentRepository;
import com.shramii.repository.ProcessedWebhookEventRepository;
import com.shramii.repository.UserRepository;
import com.shramii.repository.mongo.LocationPingRepository;
import com.shramii.security.JwtService;
import com.shramii.service.StripeGateway;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.reset;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:shramii_suite_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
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
public abstract class BaseIntegrationTest {

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected ObjectMapper objectMapper;

    @Autowired
    protected UserRepository userRepository;

    @Autowired
    protected OrderRepository orderRepository;

    @Autowired
    protected PaymentRepository paymentRepository;

    @Autowired
    protected ProcessedWebhookEventRepository processedWebhookEventRepository;

    @Autowired
    protected JwtService jwtService;

    @MockitoBean
    protected LocationPingRepository locationPingRepository;

    @MockitoSpyBean
    protected StripeGateway stripeGateway;

    @BeforeEach
    void cleanDatabaseAndMocks() {
        processedWebhookEventRepository.deleteAll();
        paymentRepository.deleteAll();
        orderRepository.deleteAll();
        userRepository.deleteAll();
        reset(locationPingRepository, stripeGateway);
    }

    protected User saveUser(String name, String email, Role role) {
        User user = new User();
        user.setName(name);
        user.setEmail(email);
        user.setPasswordHash("hashed");
        user.setRole(role);
        return userRepository.save(user);
    }

    protected Order saveOrder(User customer, User agent, OrderStatus status, long amountInPaise) {
        Order order = new Order();
        order.setCustomer(customer);
        order.setAgent(agent);
        order.setDeliveryAddress("123 Test Street");
        order.setAmountInPaise(amountInPaise);
        order.setStatus(status);
        return orderRepository.save(order);
    }

    protected Payment savePayment(Order order, String sessionId, PaymentStatus status) {
        Payment payment = new Payment();
        payment.setOrder(order);
        payment.setStripeSessionId(sessionId);
        payment.setStatus(status);
        payment.setAmountInPaise(order.getAmountInPaise());
        return paymentRepository.save(payment);
    }

    protected String bearerFor(User user) {
        return "Bearer " + jwtService.generateToken(user);
    }
}
