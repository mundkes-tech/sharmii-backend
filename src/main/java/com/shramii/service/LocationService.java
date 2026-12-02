package com.shramii.service;

import com.shramii.config.TrackingProperties;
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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class LocationService {

    private static final String TOPIC_PREFIX = "/topic/order/";
    private static final String USER_ERRORS_QUEUE = "/queue/errors";
    private static final int MAX_TRACKED_ORDERS = 10_000;
    private static final double EARTH_RADIUS_METERS = 6_371_000.0;

    private final OrderRepository orderRepository;
    private final LocationPingRepository locationPingRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final TrackingProperties trackingProperties;

    // An app restart simply clears this in-memory map; the next ping for any active order
    // finds no cached baseline, persists once to MongoDB, and resumes deduplicating harmlessly.
    private final Map<Long, SavedCoordinates> lastSavedByOrder = Collections.synchronizedMap(
            new LinkedHashMap<>(128, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Long, SavedCoordinates> eldest) {
                    return size() > MAX_TRACKED_ORDERS;
                }
            }
    );

    public void processLocationPing(LocationMessage message, AuthenticatedUser sender) {
        if (!isAuthorizedAgentForOrder(message, sender)) {
            return;
        }
        Instant now = Instant.now();
        persistIfMoved(message, sender.id(), now);
        LocationUpdate update = new LocationUpdate(
                message.orderId(), message.latitude(), message.longitude(), now
        );
        messagingTemplate.convertAndSend(TOPIC_PREFIX + message.orderId(), update);
        log.debug("Broadcasted location ping userId={} orderId={}", sender.id(), message.orderId());
    }

    public LocationUpdate getLatestLocation(Long orderId, AuthenticatedUser currentUser) {
        if (!orderRepository.isAccessibleBy(orderId, currentUser.id(), currentUser.role())) {
            throw new OrderNotFoundException("Order not found");
        }
        return locationPingRepository.findTopByOrderIdOrderByRecordedAtDesc(orderId)
                .map(LocationUpdate::from)
                .orElseThrow(() -> new LocationNotFoundException("No location recorded for order"));
    }

    private boolean isAuthorizedAgentForOrder(LocationMessage message, AuthenticatedUser sender) {
        if (sender.role() != Role.AGENT) {
            sendUserError(sender.getName(), "Only assigned agents can publish location updates");
            log.warn("Rejected location ping from non-agent userId={}", sender.id());
            return false;
        }
        boolean assigned = orderRepository.existsByIdAndAgentIdAndStatus(
                message.orderId(), sender.id(), OrderStatus.ASSIGNED
        );
        if (!assigned) {
            sendUserError(sender.getName(), "Order not assigned to you or not in ASSIGNED status");
            log.warn("Rejected location ping userId={} orderId={}", sender.id(), message.orderId());
            return false;
        }
        return true;
    }

    private void persistIfMoved(LocationMessage message, Long agentId, Instant recordedAt) {
        if (!shouldSavePing(message.orderId(), message.latitude(), message.longitude())) {
            log.debug("Skipped redundant Mongo ping orderId={}", message.orderId());
            return;
        }
        savePing(message, agentId, recordedAt);
        lastSavedByOrder.put(message.orderId(), new SavedCoordinates(message.latitude(), message.longitude()));
    }

    private boolean shouldSavePing(Long orderId, double latitude, double longitude) {
        SavedCoordinates last = lastSavedByOrder.get(orderId);
        if (last == null) {
            return true;
        }
        double movedMeters = haversineMeters(last.latitude(), last.longitude(), latitude, longitude);
        return movedMeters > trackingProperties.effectiveMinMoveMeters();
    }

    private double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_METERS * c;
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

    private void sendUserError(String userKey, String message) {
        messagingTemplate.convertAndSendToUser(
                userKey, USER_ERRORS_QUEUE, new TrackingErrorResponse(message, Instant.now())
        );
    }

    private record SavedCoordinates(double latitude, double longitude) {
    }
}
