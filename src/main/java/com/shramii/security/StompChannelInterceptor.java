package com.shramii.security;

import com.shramii.exception.InvalidTokenException;
import com.shramii.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class StompChannelInterceptor implements ChannelInterceptor {

    private static final String BEARER_PREFIX = "Bearer ";
    private static final String ORDER_TOPIC_PREFIX = "/topic/order/";
    private static final String USER_ERRORS_DEST = "/user/queue/errors";

    private final JwtService jwtService;
    private final OrderRepository orderRepository;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }
        StompCommand command = accessor.getCommand();
        if (command == StompCommand.CONNECT) {
            authenticateConnect(accessor);
        } else if (command == StompCommand.SUBSCRIBE) {
            authorizeSubscribe(accessor);
        } else if (command == StompCommand.SEND) {
            requireAuthenticatedUser(accessor);
        }
        return message;
    }

    private void authenticateConnect(StompHeaderAccessor accessor) {
        String header = accessor.getFirstNativeHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            log.warn("STOMP CONNECT rejected: missing bearer header");
            throw new AccessDeniedException("Missing or invalid Authorization header");
        }
        String token = header.substring(BEARER_PREFIX.length()).trim();
        if (token.isEmpty()) {
            log.warn("STOMP CONNECT rejected: empty token");
            throw new AccessDeniedException("Missing JWT token");
        }
        try {
            AuthenticatedUser user = jwtService.parseToken(token);
            SimpleGrantedAuthority authority = new SimpleGrantedAuthority("ROLE_" + user.role().name());
            accessor.setUser(new UsernamePasswordAuthenticationToken(user, null, List.of(authority)));
            log.info("STOMP CONNECT authenticated userId={} role={}", user.id(), user.role());
        } catch (InvalidTokenException ex) {
            log.warn("STOMP CONNECT rejected: {}", ex.getMessage());
            throw new AccessDeniedException("Invalid or expired JWT token");
        }
    }

    private void authorizeSubscribe(StompHeaderAccessor accessor) {
        AuthenticatedUser user = requireAuthenticatedUser(accessor);
        String destination = accessor.getDestination();
        if (USER_ERRORS_DEST.equals(destination)) {
            return;
        }
        Long orderId = parseOrderTopicId(destination);
        if (!canSubscribeToOrder(orderId, user)) {
            log.warn("STOMP SUBSCRIBE denied userId={} orderId={}", user.id(), orderId);
            throw new AccessDeniedException("Not authorized for order subscription");
        }
        log.info("STOMP SUBSCRIBE allowed userId={} orderId={}", user.id(), orderId);
    }

    private Long parseOrderTopicId(String destination) {
        if (destination == null || !destination.startsWith(ORDER_TOPIC_PREFIX)) {
            throw new AccessDeniedException("Subscription destination not allowed");
        }
        String rawId = destination.substring(ORDER_TOPIC_PREFIX.length());
        if (rawId.isEmpty() || !rawId.chars().allMatch(Character::isDigit)) {
            throw new AccessDeniedException("Malformed order id in destination");
        }
        try {
            return Long.parseLong(rawId);
        } catch (NumberFormatException ex) {
            throw new AccessDeniedException("Malformed order id in destination");
        }
    }

    private boolean canSubscribeToOrder(Long orderId, AuthenticatedUser user) {
        return switch (user.role()) {
            case ADMIN -> orderRepository.existsById(orderId);
            case CUSTOMER -> orderRepository.existsByIdAndCustomerId(orderId, user.id());
            case AGENT -> orderRepository.existsByIdAndAgentId(orderId, user.id());
        };
    }

    private AuthenticatedUser requireAuthenticatedUser(StompHeaderAccessor accessor) {
        if (accessor.getUser() instanceof Authentication auth
                && auth.getPrincipal() instanceof AuthenticatedUser user) {
            return user;
        }
        throw new AccessDeniedException("Unauthenticated STOMP session");
    }
}
