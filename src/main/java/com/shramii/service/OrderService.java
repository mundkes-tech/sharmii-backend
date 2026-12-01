package com.shramii.service;

import com.shramii.dto.AssignOrderRequest;
import com.shramii.dto.CreateOrderRequest;
import com.shramii.dto.OrderResponse;
import com.shramii.dto.PageResponse;
import com.shramii.dto.UpdateOrderStatusRequest;
import com.shramii.dto.UserResponse;
import com.shramii.entity.Order;
import com.shramii.entity.OrderStatus;
import com.shramii.entity.Role;
import com.shramii.entity.User;
import com.shramii.exception.InvalidAgentException;
import com.shramii.exception.InvalidCredentialsException;
import com.shramii.exception.InvalidOrderStateException;
import com.shramii.exception.OrderNotFoundException;
import com.shramii.repository.OrderRepository;
import com.shramii.repository.UserRepository;
import com.shramii.security.AuthenticatedUser;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class OrderService {

    private static final int MAX_PAGE_SIZE = 50;
    private static final Set<String> ORDER_SORT_FIELDS = Set.of("createdAt", "status", "amountInPaise");
    private static final Set<String> AGENT_SORT_FIELDS = Set.of("createdAt", "name", "email");

    private final OrderRepository orderRepository;
    private final UserRepository userRepository;

    @Transactional
    public OrderResponse createOrder(CreateOrderRequest request, AuthenticatedUser currentUser) {
        User customer = userRepository.findById(currentUser.id())
                .orElseThrow(() -> new InvalidCredentialsException("Invalid authentication credentials"));

        Order order = new Order();
        order.setCustomer(customer);
        order.setDeliveryAddress(request.deliveryAddress().trim());
        order.setAmountInPaise(request.amountInPaise());
        order.setStatus(OrderStatus.CREATED);

        return OrderResponse.from(orderRepository.save(order));
    }

    @Transactional(readOnly = true)
    public PageResponse<OrderResponse> getOrders(Pageable pageable, AuthenticatedUser currentUser) {
        Pageable safePageable = sanitizePageable(pageable, ORDER_SORT_FIELDS);
        Page<Order> orders = switch (currentUser.role()) {
            case CUSTOMER -> orderRepository.findByCustomerId(currentUser.id(), safePageable);
            case AGENT -> orderRepository.findByAgentId(currentUser.id(), safePageable);
            case ADMIN -> orderRepository.findAll(safePageable);
        };
        return PageResponse.from(orders.map(OrderResponse::from));
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrderById(Long orderId, AuthenticatedUser currentUser) {
        Order order = findOrderOrThrow(orderId);
        if (!canViewOrder(order, currentUser)) {
            throw new OrderNotFoundException("Order not found");
        }
        return OrderResponse.from(order);
    }

    @Transactional
    public OrderResponse assignOrder(Long orderId, AssignOrderRequest request) {
        Order order = findOrderOrThrow(orderId);
        User agent = userRepository.findById(request.agentId())
                .filter(user -> user.getRole() == Role.AGENT)
                .orElseThrow(() -> new InvalidAgentException("Agent not found or user does not have AGENT role"));

        if (!order.getStatus().canTransitionTo(OrderStatus.ASSIGNED)) {
            throw new InvalidOrderStateException("Order must be PAID before assigning an agent");
        }

        order.setAgent(agent);
        order.setStatus(OrderStatus.ASSIGNED);
        return OrderResponse.from(orderRepository.save(order));
    }

    @Transactional
    public OrderResponse updateStatus(
            Long orderId,
            UpdateOrderStatusRequest request,
            AuthenticatedUser currentUser
    ) {
        Order order = findOrderOrThrow(orderId);
        if (!isAssignedAgent(order, currentUser.id())) {
            throw new OrderNotFoundException("Order not found");
        }

        if (request.status() != OrderStatus.DELIVERED || !order.getStatus().canTransitionTo(OrderStatus.DELIVERED)) {
            throw new InvalidOrderStateException("Order can only transition from ASSIGNED to DELIVERED");
        }

        order.setStatus(OrderStatus.DELIVERED);
        return OrderResponse.from(orderRepository.save(order));
    }

    @Transactional(readOnly = true)
    public PageResponse<UserResponse> getAgents(Pageable pageable) {
        Pageable safePageable = sanitizePageable(pageable, AGENT_SORT_FIELDS);
        Page<User> agents = userRepository.findByRole(Role.AGENT, safePageable);
        return PageResponse.from(agents.map(UserResponse::from));
    }

    private Order findOrderOrThrow(Long orderId) {
        return orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found"));
    }

    private boolean canViewOrder(Order order, AuthenticatedUser user) {
        return switch (user.role()) {
            case ADMIN -> true;
            case CUSTOMER -> order.getCustomer().getId().equals(user.id());
            case AGENT -> isAssignedAgent(order, user.id());
        };
    }

    private boolean isAssignedAgent(Order order, Long agentId) {
        return order.getAgent() != null && order.getAgent().getId().equals(agentId);
    }

    private Pageable sanitizePageable(Pageable pageable, Set<String> allowedSortFields) {
        int page = Math.max(0, pageable.getPageNumber());
        int size = Math.min(Math.max(1, pageable.getPageSize()), MAX_PAGE_SIZE);

        List<Sort.Order> validOrders = pageable.getSort().stream()
                .filter(order -> allowedSortFields.contains(order.getProperty()))
                .toList();

        Sort sort = validOrders.isEmpty()
                ? Sort.by(Sort.Direction.DESC, "createdAt")
                : Sort.by(validOrders);

        return PageRequest.of(page, size, sort);
    }
}
