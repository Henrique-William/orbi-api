package com.tech.orbi.controller;

import com.tech.orbi.Repository.CompanyRepository;
import com.tech.orbi.Repository.UserRepository;
import com.tech.orbi.dto.CompanyDto;
import com.tech.orbi.entity.Company;
import com.tech.orbi.entity.User;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@RequestMapping("/api/company")
public class CompanyController {

    public static final String DEFAULT_COMPANY_NAME = "Orbi Logística";
    public static final String DEFAULT_COMPANY_CNPJ = "00000000000100";
    public static final String DEFAULT_COMPANY_ADDRESS = "Av. Francisco Glicério, 900, Centro, Campinas - SP, CEP 13012-000";
    public static final String DEFAULT_COMPANY_CEP = "13012-000";
    public static final String DEFAULT_COMPANY_STREET = "Av. Francisco Glicério";
    public static final String DEFAULT_COMPANY_NUMBER = "900";
    public static final String DEFAULT_COMPANY_DISTRICT = "Centro";
    public static final String DEFAULT_COMPANY_CITY = "Campinas";
    public static final String DEFAULT_COMPANY_STATE = "SP";
    public static final double DEFAULT_COMPANY_LAT = -22.9056;
    public static final double DEFAULT_COMPANY_LNG = -47.0608;

    private final CompanyRepository companyRepository;
    private final UserRepository userRepository;

    public CompanyController(CompanyRepository companyRepository, UserRepository userRepository) {
        this.companyRepository = companyRepository;
        this.userRepository = userRepository;
    }

    @Transactional
    @GetMapping("/me")
    public ResponseEntity<CompanyDto> getMyCompany(Authentication authentication) {
        User user = resolveAuthenticatedUser(authentication);
        Company company = ensureUserCompany(user);
        return ResponseEntity.ok(toDto(company));
    }

    @Transactional
    @PutMapping("/me")
    public ResponseEntity<CompanyDto> updateMyCompany(
            @RequestBody CompanyDto dto,
            Authentication authentication) {
        User user = resolveAuthenticatedUser(authentication);
        Company company = ensureUserCompany(user);

        if (dto != null) {
            if (dto.name() != null && !dto.name().isBlank()) {
                company.setName(dto.name().trim());
            }
            if (dto.cnpj() != null && !dto.cnpj().isBlank()) {
                String cleanCnpj = dto.cnpj().replaceAll("\\D", "");
                if (!cleanCnpj.isEmpty()) {
                    company.setCnpj(cleanCnpj.length() > 14 ? cleanCnpj.substring(0, 14) : cleanCnpj);
                }
            }
            if (dto.address() != null) {
                company.setAddress(dto.address().trim());
            }
            if (dto.cep() != null) {
                company.setCep(dto.cep().trim());
            }
            if (dto.street() != null) {
                company.setStreet(dto.street().trim());
            }
            if (dto.number() != null) {
                company.setNumber(dto.number().trim());
            }
            if (dto.district() != null) {
                company.setDistrict(dto.district().trim());
            }
            if (dto.city() != null) {
                company.setCity(dto.city().trim());
            }
            if (dto.state() != null) {
                company.setState(dto.state().trim().toUpperCase());
            }
            if (dto.latitude() != null) {
                company.setLatitude(dto.latitude());
            }
            if (dto.longitude() != null) {
                company.setLongitude(dto.longitude());
            }
            company = companyRepository.save(company);
        }

        return ResponseEntity.ok(toDto(company));
    }

    private User resolveAuthenticatedUser(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof Jwt jwt)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Usuário não autenticado.");
        }
        try {
            UUID userId = UUID.fromString(jwt.getSubject());
            return userRepository.findById(userId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuário não encontrado."));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Identificador de usuário inválido no token.");
        }
    }

    private Company ensureUserCompany(User user) {
        Company company = user.getCompany();
        if (company == null) {
            company = companyRepository.findByCnpj(DEFAULT_COMPANY_CNPJ)
                    .orElseGet(() -> companyRepository.findAll().stream().findFirst().orElseGet(() -> {
                        Company c = new Company();
                        c.setName(DEFAULT_COMPANY_NAME);
                        c.setCnpj(DEFAULT_COMPANY_CNPJ);
                        c.setAddress(DEFAULT_COMPANY_ADDRESS);
                        c.setCep(DEFAULT_COMPANY_CEP);
                        c.setStreet(DEFAULT_COMPANY_STREET);
                        c.setNumber(DEFAULT_COMPANY_NUMBER);
                        c.setDistrict(DEFAULT_COMPANY_DISTRICT);
                        c.setCity(DEFAULT_COMPANY_CITY);
                        c.setState(DEFAULT_COMPANY_STATE);
                        c.setLatitude(DEFAULT_COMPANY_LAT);
                        c.setLongitude(DEFAULT_COMPANY_LNG);
                        return companyRepository.save(c);
                    }));
            user.setCompany(company);
            userRepository.save(user);
        } else if (company.getAddress() == null || company.getAddress().isBlank()) {
            company.setAddress(DEFAULT_COMPANY_ADDRESS);
            company.setCep(DEFAULT_COMPANY_CEP);
            company.setStreet(DEFAULT_COMPANY_STREET);
            company.setNumber(DEFAULT_COMPANY_NUMBER);
            company.setDistrict(DEFAULT_COMPANY_DISTRICT);
            company.setCity(DEFAULT_COMPANY_CITY);
            company.setState(DEFAULT_COMPANY_STATE);
            if (company.getLatitude() == null) company.setLatitude(DEFAULT_COMPANY_LAT);
            if (company.getLongitude() == null) company.setLongitude(DEFAULT_COMPANY_LNG);
            company = companyRepository.save(company);
        }
        return company;
    }

    private CompanyDto toDto(Company company) {
        return new CompanyDto(
                company.getId(),
                company.getName(),
                company.getCnpj(),
                company.getAddress(),
                company.getCep(),
                company.getStreet(),
                company.getNumber(),
                company.getDistrict(),
                company.getCity(),
                company.getState(),
                company.getLatitude(),
                company.getLongitude()
        );
    }
}
