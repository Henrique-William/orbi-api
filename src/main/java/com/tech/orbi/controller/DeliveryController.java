package com.tech.orbi.controller;

import com.tech.orbi.Repository.DeliveryRepository;
import com.tech.orbi.Repository.RouteRepository;
import com.tech.orbi.dto.DeliveryDetailsDto;
import com.tech.orbi.dto.DeliveryDto;
import com.tech.orbi.entity.Delivery;
import com.tech.orbi.entity.DeliveryStatus;
import com.tech.orbi.entity.Route;
import com.tech.orbi.entity.RouteStatus;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/deliveries")
public class DeliveryController {

    private final DeliveryRepository deliveryRepository;
    private final RouteRepository routeRepository;

    public DeliveryController(DeliveryRepository deliveryRepository, RouteRepository routeRepository) {
        this.deliveryRepository = deliveryRepository;
        this.routeRepository = routeRepository;
    }

    @PatchMapping("/{id}/next-status")
    @Transactional
    @PreAuthorize("hasAuthority('SCOPE_DRIVER') or hasAuthority('SCOPE_ADMIN') or hasAuthority('SCOPE_BASIC')")
    public ResponseEntity<Void> nextStatus(@PathVariable Long id, Authentication authentication) {

        var delivery = deliveryRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Entrega não encontrada"));

        // Validação de segurança: O usuário/motorista tem permissão para esta entrega?
        validateDriverOwnership(delivery, authentication);

        if (delivery.getRoute() == null || delivery.getRoute().getDriver() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Não é possível avançar o status da entrega pois a rota não possui motorista atribuído.");
        }

        switch (delivery.getStatus()) {
            case TO_BE_DELIVERED, SKIPPED -> {
                delivery.setStatus(DeliveryStatus.IN_TRANSIT);
                delivery.setPickedUpAt(LocalDateTime.now());
            }
            case IN_TRANSIT -> {
                delivery.setStatus(DeliveryStatus.OUT_FOR_DELIVERY);
            }
            case OUT_FOR_DELIVERY -> {
                delivery.setStatus(DeliveryStatus.DELIVERED);
                delivery.setDeliveredAt(LocalDateTime.now());
            }
            case DELIVERED, CANCELLED ->
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A entrega já foi finalizada.");
            default ->
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Transição de status inválida.");
        }

        deliveryRepository.save(delivery);

        updateRouteStatusOnDeliveryChange(delivery.getRoute());

        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{id}/delivered")
    @Transactional
    @PreAuthorize("hasAuthority('SCOPE_DRIVER') or hasAuthority('SCOPE_ADMIN') or hasAuthority('SCOPE_BASIC')")
    public ResponseEntity<Void> deliverStop(@PathVariable Long id, Authentication authentication) {

        var delivery = deliveryRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Entrega não encontrada"));

        validateDriverOwnership(delivery, authentication);

        if (delivery.getRoute() == null || delivery.getRoute().getDriver() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Não é possível avançar o status da entrega pois a rota não possui motorista atribuído.");
        }

        if (delivery.getStatus() == DeliveryStatus.DELIVERED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A entrega já foi finalizada.");
        }

        if (delivery.getStatus() == DeliveryStatus.CANCELLED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Não é possível concluir uma entrega cancelada.");
        }

        delivery.setStatus(DeliveryStatus.DELIVERED);
        delivery.setDeliveredAt(LocalDateTime.now());
        deliveryRepository.save(delivery);

        updateRouteStatusOnDeliveryChange(delivery.getRoute());

        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{id}/cancel")
    @Transactional
    @PreAuthorize("hasAuthority('SCOPE_DRIVER') or hasAuthority('SCOPE_ADMIN') or hasAuthority('SCOPE_BASIC')")
    public ResponseEntity<Void> cancelDelivery(
            @PathVariable Long id,
            @RequestBody(required = false) DeliveryDetailsDto body,
            Authentication authentication
    ) {

        var delivery = deliveryRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Entrega não encontrada"));

        // Validação de segurança
        validateDriverOwnership(delivery, authentication);

        if (delivery.getStatus() == DeliveryStatus.DELIVERED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Não é possível cancelar uma entrega já finalizada.");
        }

        if (delivery.getStatus() == DeliveryStatus.CANCELLED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A entrega já está cancelada.");
        }

        delivery.setStatus(DeliveryStatus.CANCELLED);
        if (body != null && body.details() != null && !body.details().isBlank()) {
            delivery.setDetails(body.details().trim());
        }
        deliveryRepository.save(delivery);

        updateRouteStatusOnDeliveryChange(delivery.getRoute());

        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{id}/skip")
    @Transactional
    @PreAuthorize("hasAuthority('SCOPE_DRIVER') or hasAuthority('SCOPE_ADMIN') or hasAuthority('SCOPE_BASIC')")
    public ResponseEntity<Void> skipDelivery(
            @PathVariable Long id,
            @RequestBody(required = false) DeliveryDetailsDto body,
            Authentication authentication
    ) {

        var delivery = deliveryRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Entrega não encontrada"));

        // Validação de segurança
        validateDriverOwnership(delivery, authentication);

        if (delivery.getStatus() == DeliveryStatus.DELIVERED || delivery.getStatus() == DeliveryStatus.CANCELLED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Não é possível pular uma entrega já finalizada.");
        }

        if (delivery.getStatus() == DeliveryStatus.SKIPPED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A entrega já se encontra pulada.");
        }

        delivery.setStatus(DeliveryStatus.SKIPPED);
        if (body != null && body.details() != null && !body.details().isBlank()) {
            delivery.setDetails(body.details().trim());
        }

        Route route = delivery.getRoute();
        if (route != null && route.getId() != null) {
            List<Delivery> deliveries = deliveryRepository.findByRouteId(route.getId());
            if (deliveries != null && deliveries.size() > 1) {
                boolean hasReturnEndpoint = deliveries.size() >= 3
                        && route.getTotalStops() != null
                        && route.getTotalStops() == deliveries.size() - 2;

                int targetOrder = hasReturnEndpoint ? (deliveries.size() - 1) : deliveries.size();
                int currentOrder = delivery.getOrder();

                if (currentOrder < targetOrder) {
                    for (Delivery d : deliveries) {
                        if (d.getId().equals(delivery.getId())) {
                            d.setOrder(targetOrder);
                            d.setStatus(DeliveryStatus.SKIPPED);
                            if (body != null && body.details() != null && !body.details().isBlank()) {
                                d.setDetails(body.details().trim());
                            }
                        } else if (d.getOrder() > currentOrder && d.getOrder() <= targetOrder) {
                            d.setOrder(d.getOrder() - 1);
                        }
                    }
                    deliveryRepository.saveAll(deliveries);
                } else {
                    deliveryRepository.save(delivery);
                }
            } else {
                deliveryRepository.save(delivery);
            }
            updateRouteStatusOnDeliveryChange(route);
        } else {
            deliveryRepository.save(delivery);
        }

        return ResponseEntity.noContent().build();
    }

    private void updateRouteStatusOnDeliveryChange(Route route) {
        if (route == null || route.getId() == null) return;
        if (route.getStatus() == RouteStatus.COMPLETED || route.getStatus() == RouteStatus.CANCELLED) {
            return;
        }

        List<Delivery> deliveries = deliveryRepository.findByRouteId(route.getId());
        if (deliveries != null && !deliveries.isEmpty()) {
            boolean allFinalized = deliveries.stream()
                    .allMatch(d -> d.getStatus() == DeliveryStatus.DELIVERED
                            || d.getStatus() == DeliveryStatus.CANCELLED);

            if (allFinalized) {
                route.setStatus(RouteStatus.COMPLETED);
                route.setFinalizedAt(LocalDateTime.now());
                routeRepository.save(route);
            } else if (route.getStatus() == RouteStatus.ASSIGNED || (route.getStatus() == RouteStatus.CREATED && route.getDriver() != null)) {
                route.setStatus(RouteStatus.IN_PROGRESS);
                routeRepository.save(route);
            }
        }
    }

    private void validateDriverOwnership(Delivery delivery, Authentication authentication) {
        if (authentication == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Você não tem permissão para alterar esta entrega.");
        }

        boolean isAdmin = authentication.getAuthorities() != null && authentication.getAuthorities().stream()
                .anyMatch(a -> "SCOPE_ADMIN".equals(a.getAuthority()));

        if (isAdmin) return;

        if (!(authentication.getPrincipal() instanceof Jwt jwt)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Você não tem permissão para alterar esta entrega.");
        }

        UUID userIdFromToken;
        try {
            userIdFromToken = UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Token inválido ou sem identificador de usuário.");
        }

        var route = delivery.getRoute();
        boolean isAssignedDriver = route != null
                && route.getDriver() != null
                && route.getDriver().getUserId() != null
                && route.getDriver().getUserId().equals(userIdFromToken);
        boolean isCreator = route != null
                && route.getCreatedBy() != null
                && route.getCreatedBy().getId() != null
                && route.getCreatedBy().getId().equals(userIdFromToken);

        if (!isAssignedDriver && !isCreator) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Você não tem permissão para alterar esta entrega.");
        }
    }

    @GetMapping("/route/{routeId}")
    public ResponseEntity<List<DeliveryDto>> getDeliveriesByRouteId(@PathVariable Long routeId, Authentication authentication) {
        if (!routeRepository.existsById(routeId)) {
            return ResponseEntity.notFound().build();
        }

        if (isDriver(authentication)) {
            routeRepository.findById(routeId).ifPresent(route -> validateRouteAccess(route, authentication));
        }

        var deliveries = deliveryRepository.findByRouteId(routeId);
        var response = deliveries.stream()
                .map(this::toDeliveryDto)
                .toList();

        return ResponseEntity.ok(response);
    }

    public ResponseEntity<List<DeliveryDto>> getDeliveriesByRouteId(Long routeId) {
        return getDeliveriesByRouteId(routeId, null);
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

    private void validateRouteAccess(Route route, Authentication authentication) {
        if (!isDriver(authentication)) {
            return;
        }
        if (!(authentication.getPrincipal() instanceof Jwt jwt)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Você não tem permissão para visualizar as entregas desta rota.");
        }
        UUID driverUserId;
        try {
            driverUserId = UUID.fromString(jwt.getSubject());
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Token inválido ou sem identificador de usuário.");
        }
        boolean isAssigned = route.getDriver() != null
                && route.getDriver().getUserId() != null
                && route.getDriver().getUserId().equals(driverUserId);

        if (!isAssigned) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Você não tem permissão para visualizar as entregas desta rota.");
        }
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
