package com.shramii.dto;

import com.shramii.entity.LocationPing;

import java.time.Instant;

public record LocationUpdate(
        Long orderId,
        double latitude,
        double longitude,
        Instant timestamp
) {

    public static LocationUpdate from(LocationPing ping) {
        return new LocationUpdate(
                ping.getOrderId(),
                ping.getLatitude(),
                ping.getLongitude(),
                ping.getRecordedAt()
        );
    }
}
