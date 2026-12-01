package com.shramii.controller;

import com.shramii.dto.AssignOrderRequest;
import com.shramii.dto.CreateOrderRequest;
import com.shramii.dto.OrderResponse;
import com.shramii.dto.PageResponse;
import com.shramii.dto.UpdateOrderStatusRequest;
import com.shramii.dto.UserResponse;
import com.shramii.security.AuthenticatedUser;
import com.shramii.service.OrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    @PostMapping("/orders")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ResponseEntity<OrderResponse> createOrder(
            @Valid @RequestBody CreateOrderRequest request,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(orderService.createOrder(request, currentUser));
    }

    @GetMapping("/orders")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<PageResponse<OrderResponse>> getOrders(
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ResponseEntity.ok(orderService.getOrders(pageable, currentUser));
    }

    @GetMapping("/orders/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<OrderResponse> getOrderById(
            @PathVariable Long id,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ResponseEntity.ok(orderService.getOrderById(id, currentUser));
    }

    @PatchMapping("/orders/{id}/assign")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<OrderResponse> assignOrder(
            @PathVariable Long id,
            @Valid @RequestBody AssignOrderRequest request
    ) {
        return ResponseEntity.ok(orderService.assignOrder(id, request));
    }

    @PatchMapping("/orders/{id}/status")
    @PreAuthorize("hasRole('AGENT')")
    public ResponseEntity<OrderResponse> updateStatus(
            @PathVariable Long id,
            @Valid @RequestBody UpdateOrderStatusRequest request,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ResponseEntity.ok(orderService.updateStatus(id, request, currentUser));
    }

    @GetMapping("/admin/agents")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<PageResponse<UserResponse>> getAgents(
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return ResponseEntity.ok(orderService.getAgents(pageable));
    }
}
