package com.shramii.repository;

import com.shramii.entity.Order;
import com.shramii.entity.OrderStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderRepository extends JpaRepository<Order, Long> {

    Page<Order> findByCustomerId(Long customerId, Pageable pageable);

    Page<Order> findByAgentId(Long agentId, Pageable pageable);

    boolean existsByIdAndCustomerId(Long id, Long customerId);

    boolean existsByIdAndAgentId(Long id, Long agentId);

    boolean existsByIdAndAgentIdAndStatus(Long id, Long agentId, OrderStatus status);
}
