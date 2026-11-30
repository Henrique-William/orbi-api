package com.tech.orbi.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record CompanyDto(
        Long id,
        String name,
        String cnpj,
        String address,
        String cep,
        String street,
        String number,
        String district,
        String city,
        String state,
        Double latitude,
        Double longitude
) {
}
