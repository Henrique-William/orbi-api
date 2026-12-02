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

        @JsonAlias({"startLocation", "startPoint", "origin", "departure", "partida", "pontoPartida", "pontoDePartida", "start"})
        LocationDto startLocation,

        @JsonAlias({"endLocation", "endPoint", "destination", "returnLocation", "arrival", "chegada", "retorno", "pontoChegada", "pontoDeChegada", "pontoRetorno", "pontoDeRetorno", "differentEndLocation", "differentArrivalLocation", "end"})
        LocationDto endLocation,

        @JsonAlias({"separateReturn", "differentReturn", "isDifferentReturn", "hasDifferentReturn", "isSeparateReturn", "retornoDiferente", "hasSeparateReturn"})
        Boolean separateReturn
) {
    public RouteOptimizeRequestDto(String driverId, List<LocationDto> locations) {
        this(null, driverId, locations, null, null, null);
    }

    public RouteOptimizeRequestDto(String name, String driverId, List<LocationDto> locations) {
        this(name, driverId, locations, null, null, null);
    }
}
