package com.tech.orbi.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record RouteOptimizeRequestDto(
        @JsonAlias({"name", "routeName", "code"})
        String name,

        @JsonAlias({"assignedDriverId", "driverId", "assignedDriver"})
        String driverId,

        @JsonAlias({"locations", "stops"})
        List<LocationDto> locations,

        @JsonAlias({"startLocation", "origin", "departure"})
        LocationDto startLocation,

        @JsonAlias({"endLocation", "destination", "returnLocation", "arrival"})
        LocationDto endLocation,

        @JsonAlias({"separateReturn", "differentReturn"})
        Boolean separateReturn
) {
    public RouteOptimizeRequestDto(String driverId, List<LocationDto> locations) {
        this(null, driverId, locations, null, null, null);
    }

    public RouteOptimizeRequestDto(String name, String driverId, List<LocationDto> locations) {
        this(name, driverId, locations, null, null, null);
    }
}
