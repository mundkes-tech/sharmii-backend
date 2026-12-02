package com.shramii.service;

import com.shramii.dto.AssignOrderRequest;
import com.shramii.dto.OrderResponse;
import com.shramii.dto.UpdateOrderStatusRequest;
import com.shramii.entity.Order;
import com.shramii.entity.OrderStatus;
import com.shramii.entity.Role;
import com.shramii.entity.User;
import com.shramii.exception.InvalidOrderStateException;
import com.shramii.repository.OrderRepository;
import com.shramii.repository.UserRepository;
import com.shramii.support.TestFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private OrderService orderService;

    @Test
    void validAssignedToDeliveredTransitionUpdatesStatusAndSavesOnce() {
        User customer = TestFixtures.user(1L, Role.CUSTOMER);
        User agent = TestFixtures.user(2L, Role.AGENT);
        Order order = TestFixtures.order(10L, customer, agent, OrderStatus.ASSIGNED, 5000L);
        when(orderRepository.findById(10L)).thenReturn(Optional.of(order));
        when(orderRepository.save(order)).thenReturn(order);

        OrderResponse response = orderService.updateStatus(
                10L, new UpdateOrderStatusRequest(OrderStatus.DELIVERED), TestFixtures.principal(agent)
        );

        assertThat(response.status()).isEqualTo(OrderStatus.DELIVERED);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.DELIVERED);
        verify(orderRepository).save(order);
    }

    @ParameterizedTest
    @MethodSource("invalidUpdateTransitions")
    void invalidUpdateStatusTransitionThrowsConflictAndNeverSaves(OrderStatus initial, OrderStatus target) {
        User customer = TestFixtures.user(1L, Role.CUSTOMER);
        User agent = TestFixtures.user(2L, Role.AGENT);
        Order order = TestFixtures.order(10L, customer, agent, initial, 5000L);
        when(orderRepository.findById(10L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> orderService.updateStatus(
                10L, new UpdateOrderStatusRequest(target), TestFixtures.principal(agent)
        )).isInstanceOf(InvalidOrderStateException.class);

        assertThat(order.getStatus()).isEqualTo(initial);
        verify(orderRepository, never()).save(any());
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"CREATED", "ASSIGNED", "DELIVERED"})
    void assignOrderWithNonPaidStatusThrowsConflictAndNeverSaves(OrderStatus initial) {
        User customer = TestFixtures.user(1L, Role.CUSTOMER);
        User agent = TestFixtures.user(2L, Role.AGENT);
        Order order = TestFixtures.order(10L, customer, null, initial, 5000L);
        when(orderRepository.findById(10L)).thenReturn(Optional.of(order));
        when(userRepository.findById(2L)).thenReturn(Optional.of(agent));

        assertThatThrownBy(() -> orderService.assignOrder(10L, new AssignOrderRequest(2L)))
                .isInstanceOf(InvalidOrderStateException.class);

        assertThat(order.getStatus()).isEqualTo(initial);
        assertThat(order.getAgent()).isNull();
        verify(orderRepository, never()).save(any());
    }

    private static Stream<Arguments> invalidUpdateTransitions() {
        return Stream.of(
                Arguments.of(OrderStatus.CREATED, OrderStatus.DELIVERED),
                Arguments.of(OrderStatus.PAID, OrderStatus.DELIVERED),
                Arguments.of(OrderStatus.DELIVERED, OrderStatus.DELIVERED),
                Arguments.of(OrderStatus.ASSIGNED, OrderStatus.CREATED),
                Arguments.of(OrderStatus.ASSIGNED, OrderStatus.PAID),
                Arguments.of(OrderStatus.ASSIGNED, OrderStatus.ASSIGNED)
        );
    }
}
