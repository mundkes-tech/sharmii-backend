package com.shramii.repository;

import com.shramii.entity.Order;
import com.shramii.entity.OrderStatus;
import com.shramii.entity.Role;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {

    @EntityGraph(attributePaths = {"customer", "agent"})
    Page<Order> findByCustomerId(Long customerId, Pageable pageable);

    @EntityGraph(attributePaths = {"customer", "agent"})
    Page<Order> findByAgentId(Long agentId, Pageable pageable);

    @Override
    @EntityGraph(attributePaths = {"customer", "agent"})
    Page<Order> findAll(Pageable pageable);

    @Override
    @EntityGraph(attributePaths = {"customer", "agent"})
    Optional<Order> findById(Long id);

    boolean existsByIdAndCustomerId(Long id, Long customerId);

    boolean existsByIdAndAgentId(Long id, Long agentId);

    boolean existsByIdAndAgentIdAndStatus(Long id, Long agentId, OrderStatus status);

    default boolean isAccessibleBy(Long orderId, Long userId, Role role) {
        return switch (role) {
            case ADMIN -> existsById(orderId);
            case CUSTOMER -> existsByIdAndCustomerId(orderId, userId);
            case AGENT -> existsByIdAndAgentId(orderId, userId);
        };
    }
}
