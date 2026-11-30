package com.tech.orbi.dto;

import com.tech.orbi.entity.DeliveryStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record DeliveryDto(
        Long id,
        int order,
        DeliveryStatus status,
        String address,
        BigDecimal latitude,
        BigDecimal longitude,
        String recipientEmail,
        String details,
        LocalDateTime pickedUpAt,
        LocalDateTime deliveredAt,
        Integer originalOrder
) {
    public DeliveryDto(
            Long id,
            int order,
            DeliveryStatus status,
            String address,
            BigDecimal latitude,
            BigDecimal longitude,
            String recipientEmail,
            String details,
            LocalDateTime pickedUpAt,
            LocalDateTime deliveredAt
    ) {
        this(id, order, status, address, latitude, longitude, recipientEmail, details, pickedUpAt, deliveredAt, null);
    }

    public DeliveryDto(
            Long id,
            int order,
            DeliveryStatus status,
            String address,
            BigDecimal latitude,
            BigDecimal longitude,
            String recipientEmail,
            LocalDateTime pickedUpAt,
            LocalDateTime deliveredAt
    ) {
        this(id, order, status, address, latitude, longitude, recipientEmail, null, pickedUpAt, deliveredAt, null);
    }

    public DeliveryDto(
            Long id,
            int order,
            DeliveryStatus status,
            String address,
            LocalDateTime pickedUpAt,
            LocalDateTime deliveredAt
    ) {
        this(id, order, status, address, null, null, null, null, pickedUpAt, deliveredAt, null);
    }
}
