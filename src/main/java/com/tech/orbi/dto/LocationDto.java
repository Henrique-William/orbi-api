package com.tech.orbi.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.UUID;

@JsonIgnoreProperties(ignoreUnknown = true)
public record LocationDto(
        @JsonAlias({"address", "street", "formattedAddress", "name", "endereco"})
        String address,

        @JsonAlias({"latitude", "lat"})
        double latitude,

        @JsonAlias({"longitude", "lng", "lon", "long"})
        double longitude,

        @JsonAlias({"recipientEmail", "email"})
        String recipientEmail,

        @JsonAlias({"recipientName", "name", "recipient", "destinatario"})
        String recipientName,

        @JsonAlias({"recipientPhone", "phone", "telefone"})
        String recipientPhone,

        @JsonAlias({"packageDetails", "details", "packages", "pacote", "detalhes"})
        String packageDetails,

        @JsonAlias({"originalIndex", "originalOrder", "order", "ordem"})
        Integer originalIndex
) {
    public LocationDto(String address, double latitude, double longitude) {
        this(address, latitude, longitude, null, null, null, null, null);
    }

    public LocationDto(String address, double latitude, double longitude, UUID driverId) {
        this(address, latitude, longitude, null, null, null, null, null);
    }

    public LocationDto(
            String address,
            double latitude,
            double longitude,
            String recipientEmail,
            String recipientName,
            String recipientPhone,
            String packageDetails
    ) {
        this(address, latitude, longitude, recipientEmail, recipientName, recipientPhone, packageDetails, null);
    }
}
