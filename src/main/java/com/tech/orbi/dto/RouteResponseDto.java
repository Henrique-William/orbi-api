package com.tech.orbi.dto;

import com.tech.orbi.entity.Driver;
import com.tech.orbi.entity.RouteStatus;

import java.time.LocalDateTime;
import java.util.UUID;

public record RouteResponseDto(
        Long id,
        String name,
        Driver driverId,
        UUID createdBy,
        String driverName,
        RouteStatus status,
        double totalDistance,
        double totalCost,
        Integer totalStops,
        Integer estimatedDurationSeconds,
        Long completedDurationSeconds,
        LocalDateTime createdAt,
        LocalDateTime assignedAt,
        LocalDateTime finalizedAt
) {
    public RouteResponseDto(
            Long id,
            String name,
            Driver driverId,
            UUID createdBy,
            String driverName,
            RouteStatus status,
            double totalDistance,
            double totalCost,
            Integer totalStops,
            LocalDateTime createdAt,
            LocalDateTime assignedAt,
            LocalDateTime finalizedAt
    ) {
        this(id, name, driverId, createdBy, driverName, status, totalDistance, totalCost, totalStops, null, null, createdAt, assignedAt, finalizedAt);
    }

    public RouteResponseDto(
            Long id,
            Driver driverId,
            UUID createdBy,
            String driverName,
            RouteStatus status,
            double totalDistance,
            double totalCost,
            Integer totalStops,
            LocalDateTime createdAt,
            LocalDateTime assignedAt,
            LocalDateTime finalizedAt
    ) {
        this(id, null, driverId, createdBy, driverName, status, totalDistance, totalCost, totalStops, null, null, createdAt, assignedAt, finalizedAt);
    }
}
