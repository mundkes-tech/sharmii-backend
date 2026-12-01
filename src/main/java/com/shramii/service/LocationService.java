package com.shramii.service;

import com.shramii.dto.LocationMessage;
import com.shramii.dto.LocationUpdate;
import com.shramii.dto.TrackingErrorResponse;
import com.shramii.entity.LocationPing;
import com.shramii.entity.OrderStatus;
import com.shramii.entity.Role;
import com.shramii.exception.LocationNotFoundException;
import com.shramii.exception.OrderNotFoundException;
import com.shramii.repository.OrderRepository;
import com.shramii.repository.mongo.LocationPingRepository;
import com.shramii.security.AuthenticatedUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Slf4j
@Service
@RequiredArgsConstructor
public class LocationService {

    private static final String TOPIC_PREFIX = "/topic/order/";
    private static final String USER_ERRORS_QUEUE = "/queue/errors";

    private final OrderRepository orderRepository;
    private final LocationPingRepository locationPingRepository;
    private final SimpMessagingTemplate messagingTemplate;

    public void processLocationPing(LocationMessage message, AuthenticatedUser sender) {
        if (sender.role() != Role.AGENT) {
            sendUserError(sender.getName(), "Only assigned agents can publish location updates");
            log.warn("Rejected location ping from non-agent userId={}", sender.id());
            return;
        }
        boolean assigned = orderRepository.existsByIdAndAgentIdAndStatus(
                message.orderId(), sender.id(), OrderStatus.ASSIGNED
        );
        if (!assigned) {
            sendUserError(sender.getName(), "Order not assigned to you or not in ASSIGNED status");
            log.warn("Rejected location ping userId={} orderId={}", sender.id(), message.orderId());
            return;
        }
        Instant now = Instant.now();
        savePing(message, sender.id(), now);
        LocationUpdate update = new LocationUpdate(
                message.orderId(), message.latitude(), message.longitude(), now
        );
        messagingTemplate.convertAndSend(TOPIC_PREFIX + message.orderId(), update);
        log.debug("Broadcasted location ping userId={} orderId={}", sender.id(), message.orderId());
    }

    public LocationUpdate getLatestLocation(Long orderId, AuthenticatedUser currentUser) {
        if (!canViewOrder(orderId, currentUser)) {
            throw new OrderNotFoundException("Order not found");
        }
        return locationPingRepository.findTopByOrderIdOrderByRecordedAtDesc(orderId)
                .map(LocationUpdate::from)
                .orElseThrow(() -> new LocationNotFoundException("No location recorded for order"));
    }

    private void savePing(LocationMessage message, Long agentId, Instant recordedAt) {
        LocationPing ping = new LocationPing();
        ping.setOrderId(message.orderId());
        ping.setAgentId(agentId);
        ping.setLatitude(message.latitude());
        ping.setLongitude(message.longitude());
        ping.setRecordedAt(recordedAt);
        locationPingRepository.save(ping);
    }

    private boolean canViewOrder(Long orderId, AuthenticatedUser user) {
        return switch (user.role()) {
            case ADMIN -> orderRepository.existsById(orderId);
            case CUSTOMER -> orderRepository.existsByIdAndCustomerId(orderId, user.id());
            case AGENT -> orderRepository.existsByIdAndAgentId(orderId, user.id());
        };
    }

    private void sendUserError(String userKey, String message) {
        messagingTemplate.convertAndSendToUser(
                userKey, USER_ERRORS_QUEUE, new TrackingErrorResponse(message, Instant.now())
        );
    }
}
