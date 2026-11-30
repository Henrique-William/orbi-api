package com.tech.orbi.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record RouteUpdateDto(
        @JsonAlias({"name", "routeName", "code"})
        String name,

        @JsonAlias({"estimatedDurationSeconds", "durationSeconds", "estimatedDuration"})
        Integer estimatedDurationSeconds,

        @JsonAlias({"completedDurationSeconds", "actualDurationSeconds", "completedDuration"})
        Long completedDurationSeconds
) {
    public RouteUpdateDto(String name) {
        this(name, null, null);
    }
}
