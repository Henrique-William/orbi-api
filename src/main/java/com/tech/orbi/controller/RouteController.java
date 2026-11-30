package com.tech.orbi.controller;

import com.tech.orbi.Repository.DeliveryRepository;
import com.tech.orbi.Repository.DriverRepository;
import com.tech.orbi.Repository.RouteRepository;
import com.tech.orbi.Repository.UserRepository;
import com.tech.orbi.dto.*;
import com.tech.orbi.entity.*;
import com.tech.orbi.service.RouteService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/route")
public class RouteController {

    private final RouteService routeService;
    private final RouteRepository routeRepository;
    private final DeliveryRepository deliveryRepository;
    private final DriverRepository driverRepository;
    private final UserRepository userRepository;

    public RouteController(RouteService routeService,
                           RouteRepository routeRepository,
                           DeliveryRepository deliveryRepository,
                           DriverRepository driverRepository,
                           UserRepository userRepository) {
        this.routeService = routeService;
        this.routeRepository = routeRepository;
        this.deliveryRepository = deliveryRepository;
        this.driverRepository = driverRepository;
        this.userRepository = userRepository;
    }

    @Transactional(rollbackFor = Exception.class)
    @PostMapping("/optimize")
    public ResponseEntity<List<LocationDto>> postBestRoute(
            @RequestBody RouteOptimizeRequestDto request,
            @RequestParam(defaultValue = "0") int startIndex,
            Authentication authentication,
            HttpServletResponse response) {

        if (request == null || request.locations() == null || request.locations().isEmpty()) {
            return ResponseEntity.badRequest().build();
        }

        List<LocationDto> locations = request.locations();
        String rawDriverId = request.driverId();
        UUID driverIdFromRequest = null;
        if (rawDriverId != null && !rawDriverId.isBlank() && !"null".equalsIgnoreCase(rawDriverId.trim())) {
            try {
                driverIdFromRequest = UUID.fromString(rawDriverId.trim());
            } catch (IllegalArgumentException e) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "O campo driverId deve ser um UUID válido no formato padrão de 36 caracteres (ex: 'a5e8f49a-6a2c-47bc-a521-4d10df3a4bc0'). Valor recebido: '" + rawDriverId + "'");
            }
        }

        Optional<Driver> driverProfileOptional = Optional.empty();

        if (driverIdFromRequest != null) {
            driverProfileOptional = driverRepository.findById(driverIdFromRequest);
            if (driverProfileOptional.isEmpty()) {
                return ResponseEntity.notFound().build();
            }
        }

        Driver driver = driverProfileOptional.orElse(null);
        List<LocationDto> optimizedRoute;
        if (request.startLocation() != null || request.endLocation() != null || request.separateReturn() != null) {
            optimizedRoute = routeService.findBestRoute(
                    locations,
                    request.startLocation(),
                    request.endLocation(),
                    request.separateReturn()
            );
        } else {
            optimizedRoute = routeService.findBestRoute(locations, startIndex);
        }

        if (response != null) {
            try {
                response.getOutputStream().write(new byte[0]);
            } catch (Exception e) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Requisição cancelada pelo cliente.");
            }
        }

        Route newRoute = new Route();
        if (request.name() != null && !request.name().isBlank()) {
            newRoute.setName(request.name().trim());
        }
        if (driver != null) {
            newRoute.setDriver(driver);
            newRoute.setStatus(RouteStatus.ASSIGNED);
            newRoute.setAssignedAt(LocalDateTime.now());
        } else {
            newRoute.setStatus(RouteStatus.CREATED);
            newRoute.setAssignedAt(null);
        }
        int deliveryStopsCount = optimizedRoute.size() >= 3 ? optimizedRoute.size() - 2 : optimizedRoute.size();
        newRoute.setTotalStops(deliveryStopsCount);

        RouteService.RouteMetrics metrics = routeService.calculateRouteMetrics(optimizedRoute, deliveryStopsCount);
        newRoute.setTotalDistance(metrics.distanceKm());
        newRoute.setEstimatedDurationSeconds(metrics.estimatedDurationSeconds());
        newRoute.setTotalCost(metrics.totalCost());

        if (authentication != null && authentication.getPrincipal() instanceof Jwt jwt) {
            try {
                UUID userId = UUID.fromString(jwt.getSubject());
                userRepository.findById(userId).ifPresent(newRoute::setCreatedBy);
            } catch (Exception ignored) {
            }
        }

        List<Delivery> deliveries = new ArrayList<>();
        for (int i = 0; i < optimizedRoute.size(); i++) {
            LocationDto location = optimizedRoute.get(i);
            Delivery delivery = new Delivery();
            delivery.setOrder(i + 1);
            delivery.setOriginalOrder(location.originalIndex() != null ? location.originalIndex() : (i + 1));
            delivery.setAddress(location.address());
            delivery.setLatitude(BigDecimal.valueOf(location.latitude()));
            delivery.setLongitude(BigDecimal.valueOf(location.longitude()));
            if (location.recipientEmail() != null) {
                delivery.setRecipientEmail(location.recipientEmail());
            }
            deliveries.add(delivery);
        }

        routeService.saveOptimizedRoute(newRoute, deliveries);

        return ResponseEntity.ok(optimizedRoute);
    }

    public ResponseEntity<List<LocationDto>> postBestRoute(
            RouteOptimizeRequestDto request,
            int startIndex) {
        return postBestRoute(request, startIndex, null, null);
    }

    @PatchMapping("/{id}/next-status")
    @Transactional
    @PreAuthorize("hasAuthority('SCOPE_DRIVER') or hasAuthority('SCOPE_ADMIN') or hasAuthority('SCOPE_BASIC')")
    public ResponseEntity<Void> nextStatus(
            @PathVariable Long id,
            @RequestBody(required = false) RouteAssignDriverDto body,
            Authentication authentication) {

        var route = routeRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Rota não encontrada"));

        validateRouteOwnership(route, authentication);

        switch (route.getStatus()) {
            case CREATED -> {
                String rawId = (body != null && body.driverId() != null)
                        ? body.driverId()
                        : (route.getDriver() != null ? route.getDriver().getUserId().toString() : null);

                if (rawId == null || rawId.isBlank() || "null".equalsIgnoreCase(rawId.trim())) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "É necessário atribuir um motorista para avançar para o status ASSIGNED.");
                }

                UUID driverId;
                try {
                    driverId = UUID.fromString(rawId.trim());
                } catch (IllegalArgumentException e) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "O campo driverId deve ser um UUID válido no formato padrão de 36 caracteres. Valor recebido: '" + rawId + "'");
                }

                Driver driver = driverRepository.findById(driverId)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Motorista não encontrado"));

                route.setDriver(driver);
                route.setAssignedAt(LocalDateTime.now());
                route.setStatus(RouteStatus.ASSIGNED);
            }
            case ASSIGNED -> {
                route.setStatus(RouteStatus.IN_PROGRESS);
            }
            case IN_PROGRESS -> {
                List<Delivery> deliveries = deliveryRepository.findByRouteId(route.getId());
                boolean hasPending = deliveries != null && deliveries.stream()
                        .anyMatch(d -> d.getStatus() != DeliveryStatus.DELIVERED
                                && d.getStatus() != DeliveryStatus.CANCELLED
                                && d.getStatus() != DeliveryStatus.SKIPPED);

                if (hasPending) {
                    route.setStatus(RouteStatus.IN_PROGRESS);
                } else {
                    route.setStatus(RouteStatus.COMPLETED);
                    route.setFinalizedAt(LocalDateTime.now());
                }
            }
            case COMPLETED, CANCELLED ->
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A rota já foi finalizada.");
            default ->
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Transição de status inválida.");
        }

        routeRepository.save(route);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{id}/assign-driver")
    @Transactional
    @PreAuthorize("hasAuthority('SCOPE_DRIVER') or hasAuthority('SCOPE_ADMIN') or hasAuthority('SCOPE_BASIC')")
    public ResponseEntity<Void> assignDriver(
            @PathVariable Long id,
            @RequestBody RouteAssignDriverDto body,
            Authentication authentication) {

        if (body == null || body.driverId() == null || body.driverId().isBlank() || "null".equalsIgnoreCase(body.driverId().trim())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "driverId é obrigatório.");
        }

        UUID driverId;
        try {
            driverId = UUID.fromString(body.driverId().trim());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "O campo driverId deve ser um UUID válido no formato padrão de 36 caracteres. Valor recebido: '" + body.driverId() + "'");
        }

        var route = routeRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Rota não encontrada"));

        validateRouteOwnership(route, authentication);

        if (route.getStatus() == RouteStatus.COMPLETED || route.getStatus() == RouteStatus.CANCELLED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Não é possível alterar motorista de uma rota já finalizada.");
        }

        Driver driver = driverRepository.findById(driverId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Motorista não encontrado"));

        route.setDriver(driver);
        route.setAssignedAt(LocalDateTime.now());
        if (route.getStatus() == RouteStatus.CREATED) {
            route.setStatus(RouteStatus.ASSIGNED);
        }

        routeRepository.save(route);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{id}/cancel")
    @Transactional
    @PreAuthorize("hasAuthority('SCOPE_DRIVER') or hasAuthority('SCOPE_ADMIN') or hasAuthority('SCOPE_BASIC')")
    public ResponseEntity<Void> cancelRoute(@PathVariable Long id, Authentication authentication) {

        var route = routeRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Rota não encontrada"));

        validateRouteOwnership(route, authentication);

        if (route.getStatus() == RouteStatus.COMPLETED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Não é possível cancelar uma rota já finalizada.");
        }

        if (route.getStatus() == RouteStatus.CANCELLED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A rota já está cancelada.");
        }

        route.setStatus(RouteStatus.CANCELLED);
        routeRepository.save(route);

        List<Delivery> deliveries = deliveryRepository.findByRouteId(route.getId());
        if (deliveries != null && !deliveries.isEmpty()) {
            for (Delivery delivery : deliveries) {
                if (delivery.getStatus() != DeliveryStatus.DELIVERED) {
                    delivery.setStatus(DeliveryStatus.CANCELLED);
                }
            }
            deliveryRepository.saveAll(deliveries);
        }

        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{id}")
    @Transactional
    @PreAuthorize("hasAuthority('SCOPE_ADMIN') or hasAuthority('SCOPE_DRIVER') or hasAuthority('SCOPE_BASIC')")
    public ResponseEntity<RouteResponseDto> updateRoute(
            @PathVariable Long id,
            @RequestBody RouteUpdateDto dto,
            Authentication authentication
    ) {
        var route = routeRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Rota não encontrada"));

        validateRouteOwnership(route, authentication);

        if (dto != null) {
            boolean changed = false;
            if (dto.name() != null) {
                String cleanName = dto.name().trim();
                route.setName(cleanName.isEmpty() ? null : cleanName);
                changed = true;
            }
            if (dto.estimatedDurationSeconds() != null && dto.estimatedDurationSeconds() > 0) {
                route.setEstimatedDurationSeconds(dto.estimatedDurationSeconds());
                changed = true;
            }
            // Coluna de duração final da rota é estritamente imutável uma vez registrada
            if (dto.completedDurationSeconds() != null && dto.completedDurationSeconds() >= 0
                    && route.getCompletedDurationSeconds() == null) {
                route.setCompletedDurationSeconds(dto.completedDurationSeconds());
                changed = true;
            }
            if (changed) {
                routeRepository.save(route);
            }
        }

        return ResponseEntity.ok(toDto(route));
    }

    @GetMapping
    public ResponseEntity<List<RouteResponseDto>> getAllRoutes(Authentication authentication) {
        List<Route> routes;
        if (isDriver(authentication)) {
            UUID driverUserId = getUserIdFromAuthentication(authentication);
            routes = driverUserId != null ? routeRepository.findByDriver_UserId(driverUserId) : List.of();
        } else {
            routes = routeRepository.findAll();
        }
        routes.forEach(this::ensureRouteMetrics);
        var response = routes.stream()
                .map(this::toDto)
                .collect(Collectors.toList());
        return ResponseEntity.ok(response);
    }

    public ResponseEntity<List<RouteResponseDto>> getAllRoutes() {
        return getAllRoutes(null);
    }

    @GetMapping("/{id}")
    public ResponseEntity<RouteResponseDto> getRouteById(@PathVariable Long id, Authentication authentication) {
        return routeRepository.findById(id)
                .map(route -> {
                    validateRouteAccess(route, authentication);
                    ensureRouteMetrics(route);
                    return ResponseEntity.ok(toDto(route));
                })
                .orElse(ResponseEntity.notFound().build());
    }

    public ResponseEntity<RouteResponseDto> getRouteById(Long id) {
        return getRouteById(id, null);
    }

    private void ensureRouteMetrics(Route route) {
        if (route == null) return;
        if (route.getEstimatedDurationSeconds() == null || route.getEstimatedDurationSeconds() == 0) {
            List<Delivery> deliveries = route.getDeliveries();
            if (deliveries != null && deliveries.size() >= 2) {
                List<LocationDto> locs = deliveries.stream()
                        .sorted(Comparator.comparingInt(Delivery::getOrder))
                        .map(d -> new LocationDto(
                                d.getAddress(),
                                d.getLatitude() != null ? d.getLatitude().doubleValue() : 0.0,
                                d.getLongitude() != null ? d.getLongitude().doubleValue() : 0.0
                        ))
                        .toList();
                int stopsCount = route.getTotalStops() != null ? route.getTotalStops() : (locs.size() >= 3 ? locs.size() - 2 : locs.size());
                RouteService.RouteMetrics metrics = routeService.calculateRouteMetrics(locs, stopsCount);
                route.setTotalDistance(metrics.distanceKm());
                route.setEstimatedDurationSeconds(metrics.estimatedDurationSeconds());
                if (route.getTotalCost() == 0.0) {
                    route.setTotalCost(metrics.totalCost());
                }
                routeRepository.save(route);
            }
        }
    }

    @GetMapping("/{id}/directions")
    public ResponseEntity<RouteDirectionsDto> getRouteDirections(@PathVariable Long id, Authentication authentication) {
        if (isDriver(authentication)) {
            Route route = routeRepository.findById(id)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Rota não encontrada"));
            validateRouteAccess(route, authentication);
        }
        return ResponseEntity.ok(routeService.getDirections(id));
    }

    public ResponseEntity<RouteDirectionsDto> getRouteDirections(Long id) {
        return getRouteDirections(id, null);
    }

    @GetMapping("/{id}/deliveries")
    public ResponseEntity<List<DeliveryDto>> getRouteDeliveries(@PathVariable Long id, Authentication authentication) {
        if (!routeRepository.existsById(id)) {
            return ResponseEntity.notFound().build();
        }

        if (isDriver(authentication)) {
            routeRepository.findById(id).ifPresent(route -> validateRouteAccess(route, authentication));
        }

        var deliveries = deliveryRepository.findByRouteId(id);
        var response = deliveries.stream()
                .map(this::toDeliveryDto)
                .toList();

        return ResponseEntity.ok(response);
    }

    public ResponseEntity<List<DeliveryDto>> getRouteDeliveries(Long id) {
        return getRouteDeliveries(id, null);
    }

    @Transactional
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('SCOPE_ADMIN')")
    public ResponseEntity<Void> deleteRoute(@PathVariable Long id) {
        if (!routeRepository.existsById(id)) {
            return ResponseEntity.notFound().build();
        }

        deliveryRepository.deleteByRouteId(id);
        routeRepository.deleteById(id);

        return ResponseEntity.noContent().build();
    }

    private boolean isDriver(Authentication authentication) {
        if (authentication == null || authentication.getAuthorities() == null) {
            return false;
        }
        boolean isAdmin = authentication.getAuthorities().stream()
                .anyMatch(a -> "SCOPE_ADMIN".equals(a.getAuthority()));
        if (isAdmin) {
            return false;
        }
        return authentication.getAuthorities().stream()
                .anyMatch(a -> "SCOPE_DRIVER".equals(a.getAuthority()));
    }

    private UUID getUserIdFromAuthentication(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof Jwt jwt) {
            try {
                return UUID.fromString(jwt.getSubject());
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private void validateRouteAccess(Route route, Authentication authentication) {
        if (!isDriver(authentication)) {
            return;
        }
        UUID driverUserId = getUserIdFromAuthentication(authentication);
        boolean isAssigned = route.getDriver() != null
                && route.getDriver().getUserId() != null
                && route.getDriver().getUserId().equals(driverUserId);

        if (!isAssigned) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Você não tem permissão para visualizar esta rota.");
        }
    }

    private void validateRouteOwnership(Route route, Authentication authentication) {
        if (authentication == null) return;
        boolean isAdmin = authentication.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("SCOPE_ADMIN"));

        if (isAdmin) return;

        if (authentication.getPrincipal() instanceof Jwt jwt) {
            UUID userIdFromToken = UUID.fromString(jwt.getSubject());
            boolean isAssignedDriver = route.getDriver() != null && route.getDriver().getUserId().equals(userIdFromToken);
            boolean isCreator = route.getCreatedBy() != null && route.getCreatedBy().getId().equals(userIdFromToken);
            if (!isAssignedDriver && !isCreator && route.getStatus() != RouteStatus.CREATED) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Você não tem permissão para alterar esta rota.");
            }
        }
    }

    private RouteResponseDto toDto(Route route) {
        Driver driver = route.getDriver();
        String driverName = driver != null ? driver.getDriverName() : null;

        return new RouteResponseDto(
                route.getId(),
                route.getName(),
                driver,
                route.getCreatedBy() != null ? route.getCreatedBy().getId() : null,
                driverName,
                route.getStatus(),
                route.getTotalDistance(),
                route.getTotalCost(),
                route.getTotalStops(),
                route.getEstimatedDurationSeconds(),
                route.getCompletedDurationSeconds(),
                route.getCreatedAt(),
                route.getAssignedAt(),
                route.getFinalizedAt()
        );
    }

    private DeliveryDto toDeliveryDto(Delivery delivery) {
        return new DeliveryDto(
                delivery.getId(),
                delivery.getOrder(),
                delivery.getStatus(),
                delivery.getAddress(),
                delivery.getLatitude(),
                delivery.getLongitude(),
                delivery.getRecipientEmail(),
                delivery.getDetails(),
                delivery.getPickedUpAt(),
                delivery.getDeliveredAt(),
                delivery.getOriginalOrder()
        );
    }

}
