package com.shramii.service;

import com.shramii.config.TrackingProperties;
import com.shramii.dto.LocationMessage;
import com.shramii.dto.LocationUpdate;
import com.shramii.dto.TrackingErrorResponse;
import com.shramii.entity.LocationPing;
import com.shramii.entity.OrderStatus;
import com.shramii.entity.Role;
import com.shramii.repository.OrderRepository;
import com.shramii.repository.mongo.LocationPingRepository;
import com.shramii.security.AuthenticatedUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LocationServiceTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private LocationPingRepository locationPingRepository;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    private LocationService locationService;

    @BeforeEach
    void setUp() {
        locationService = new LocationService(
                orderRepository,
                locationPingRepository,
                messagingTemplate,
                new TrackingProperties(Duration.ofHours(24), 5.0)
        );
    }

    @Test
    void pingFromUnassignedAgentIsRejectedAndNotSavedOrBroadcast() {
        AuthenticatedUser agent = new AuthenticatedUser(7L, "agent@test.com", Role.AGENT);
        when(orderRepository.existsByIdAndAgentIdAndStatus(10L, 7L, OrderStatus.ASSIGNED)).thenReturn(false);

        locationService.processLocationPing(new LocationMessage(10L, 12.9716, 77.5946), agent);

        verify(locationPingRepository, never()).save(any());
        verify(messagingTemplate, never()).convertAndSend(any(String.class), any(Object.class));
        verify(messagingTemplate).convertAndSendToUser(
                eq("7"), eq("/queue/errors"), any(TrackingErrorResponse.class)
        );
    }

    @Test
    void pingForNonAssignedOrderStatusIsRejectedAndNotSavedOrBroadcast() {
        AuthenticatedUser agent = new AuthenticatedUser(7L, "agent@test.com", Role.AGENT);
        when(orderRepository.existsByIdAndAgentIdAndStatus(10L, 7L, OrderStatus.ASSIGNED)).thenReturn(false);

        locationService.processLocationPing(new LocationMessage(10L, 12.9716, 77.5946), agent);

        verify(locationPingRepository, never()).save(any());
        verify(messagingTemplate, never()).convertAndSend(any(String.class), any(Object.class));
        verify(messagingTemplate).convertAndSendToUser(
                eq("7"), eq("/queue/errors"), any(TrackingErrorResponse.class)
        );
    }

    @Test
    void pingFromNonAgentUserIsRejectedAndNotSavedOrBroadcast() {
        AuthenticatedUser nonAgent = new AuthenticatedUser(5L, "cust@test.com", Role.CUSTOMER);

        locationService.processLocationPing(new LocationMessage(10L, 12.9716, 77.5946), nonAgent);

        verify(orderRepository, never()).existsByIdAndAgentIdAndStatus(any(), any(), any());
        verify(locationPingRepository, never()).save(any());
        verify(messagingTemplate, never()).convertAndSend(any(String.class), any(Object.class));
        verify(messagingTemplate).convertAndSendToUser(
                eq("5"), eq("/queue/errors"), any(TrackingErrorResponse.class)
        );
    }

    @Test
    void pingWithinMinimumDistanceIsBroadcastButNotSavedToMongo() {
        AuthenticatedUser agent = new AuthenticatedUser(7L, "agent@test.com", Role.AGENT);
        when(orderRepository.existsByIdAndAgentIdAndStatus(10L, 7L, OrderStatus.ASSIGNED)).thenReturn(true);

        locationService.processLocationPing(new LocationMessage(10L, 12.971600, 77.594600), agent);
        locationService.processLocationPing(new LocationMessage(10L, 12.971605, 77.594605), agent);

        verify(locationPingRepository, times(1)).save(any(LocationPing.class));
        verify(messagingTemplate, times(2)).convertAndSend(eq("/topic/order/10"), any(LocationUpdate.class));
    }

    @Test
    void validMovedPingIsBothSavedAndBroadcastWithServerMetadata() {
        AuthenticatedUser agent = new AuthenticatedUser(7L, "agent@test.com", Role.AGENT);
        when(orderRepository.existsByIdAndAgentIdAndStatus(10L, 7L, OrderStatus.ASSIGNED)).thenReturn(true);

        locationService.processLocationPing(new LocationMessage(10L, 12.9716, 77.5946), agent);
        locationService.processLocationPing(new LocationMessage(10L, 12.9760, 77.5946), agent);

        ArgumentCaptor<LocationPing> pingCaptor = ArgumentCaptor.forClass(LocationPing.class);
        verify(locationPingRepository, times(2)).save(pingCaptor.capture());
        assertThat(pingCaptor.getAllValues()).allSatisfy(ping -> {
            assertThat(ping.getAgentId()).isEqualTo(7L);
            assertThat(ping.getRecordedAt()).isNotNull();
        });
        verify(messagingTemplate, times(2)).convertAndSend(eq("/topic/order/10"), any(LocationUpdate.class));
    }
}
