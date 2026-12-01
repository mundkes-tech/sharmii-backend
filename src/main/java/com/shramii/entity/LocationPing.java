package com.shramii.entity;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Document("location_pings")
@Getter
@Setter
@NoArgsConstructor
public class LocationPing {

    @Id
    private String id;

    private Long orderId;

    private Long agentId;

    private double latitude;

    private double longitude;

    private Instant recordedAt;
}
