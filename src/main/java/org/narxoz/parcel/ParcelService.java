package org.narxoz.parcel;

import org.hibernate.exception.ConstraintViolationException;
import org.narxoz.facility.FacilityService;
import org.narxoz.facility.FacilityType;
import org.narxoz.domain.InvalidTransition;
import org.narxoz.notification.NotificationService;
import org.narxoz.tariff.DeliveryRoute;
import org.narxoz.tariff.TariffService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

@Service
public class ParcelService {
    private final ParcelRepository parcels;
    private final FacilityService facilities;
    private final TariffService tariffs;
    private final NotificationService notifications;

    public ParcelService(ParcelRepository parcels, FacilityService facilities, TariffService tariffs,
                         NotificationService notifications) {
        this.parcels = parcels;
        this.facilities = facilities;
        this.tariffs = tariffs;
        this.notifications = notifications;
    }

    @PreAuthorize("hasRole('CLIENT')")
    @Transactional
    public ParcelResponse register(Authentication auth, String marketplace, String externalTrackingNumber) {
        return insert(auth.getName(), marketplace, externalTrackingNumber, auth.getName());
    }

    @PreAuthorize("hasRole('OPERATOR')")
    @Transactional
    public ParcelResponse registerForClient(Authentication auth, String clientIdentifier, boolean byCode,
                                            String marketplace,
                                            String externalTrackingNumber) {
        String owner = parcels.activeClientId(clientIdentifier, byCode)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "client must exist and be active"));
        return insert(owner, marketplace, externalTrackingNumber, auth.getName());
    }

    @PreAuthorize("hasAnyRole('CLIENT', 'OPERATOR', 'ADMIN')")
    @Transactional(readOnly = true)
    public ParcelPage list(Authentication auth, String trackingNumber, ParcelStatus status, int page, int size) {
        long offset = (long) page * size;
        if (page < 0 || size < 1 || size > 100 || offset > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid parcel page or size");
        }
        String tracking = trackingNumber == null ? "" : trackingNumber.strip().toUpperCase(Locale.ROOT);
        if (tracking.length() > 64) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "tracking number must not exceed 64 characters");
        }
        var rows = parcels.findPage(ownerScope(auth), tracking, status, (int) offset, size + 1);
        return new ParcelPage(rows.stream().limit(size).map(ParcelResponse::from).toList(), rows.size() > size);
    }

    @PreAuthorize("hasAnyRole('CLIENT', 'OPERATOR', 'ADMIN')")
    @Transactional(readOnly = true)
    public ParcelSummary summary(Authentication auth) {
        return parcels.summary(ownerScope(auth));
    }

    public record ParcelPage(List<ParcelResponse> items, boolean hasNext) {}

    @PreAuthorize("hasAnyRole('CLIENT', 'OPERATOR', 'ADMIN')")
    @Transactional(readOnly = true)
    public ParcelResponse get(Authentication auth, UUID id) {
        return parcels.find(id, ownerScope(auth)).map(ParcelResponse::from)
                .orElseThrow(ParcelService::missing);
    }

    @PreAuthorize("hasAnyRole('CLIENT', 'OPERATOR', 'ADMIN')")
    @Transactional(readOnly = true)
    public List<ParcelEventResponse> history(Authentication auth, UUID id) {
        String owner = ownerScope(auth);
        parcels.find(id, owner).orElseThrow(ParcelService::missing);
        return parcels.history(id, owner.isEmpty());
    }

    @PreAuthorize("hasAnyRole('CLIENT', 'OPERATOR', 'ADMIN')")
    @Transactional(readOnly = true)
    public ParcelResponse lookup(Authentication auth, String trackingNumber) {
        String key = trackingNumber.strip();
        if (!key.matches("[Pp][Tt]-[0-9a-fA-F]{32}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid PostTrack tracking number");
        }
        return parcels.findByTrackingNumber(key.toUpperCase(Locale.ROOT), ownerScope(auth))
                .map(ParcelResponse::from).orElseThrow(ParcelService::missing);
    }

    @PreAuthorize("hasRole('OPERATOR')")
    @Transactional(readOnly = true)
    public List<ParcelStatus> availableTransitions(UUID id) {
        ParcelEntity parcel = parcels.find(id, "").orElseThrow(ParcelService::missing);
        return ParcelStatusPolicy.allowedAfter(parcel.getStatus());
    }

    @PreAuthorize("hasRole('OPERATOR')")
    @Transactional
    public ParcelResponse changeStatus(Authentication auth, UUID id, ParcelStatus next,
                                       UUID requestedFacility, UUID transitionKey) {
        ParcelEntity parcel = parcels.lock(id).orElseThrow(ParcelService::missing);
        if (transitionKey != null) {
            var applied = parcels.appliedTransition(id, transitionKey);
            if (applied.isPresent()) {
                if (applied.get().status() != next
                        || !Objects.equals(applied.get().requestedFacilityId(), requestedFacility)) {
                    throw new InvalidTransition("idempotency key was used for a different status update");
                }
                return ParcelResponse.from(parcel);
            }
        }
        ParcelStatus previous = parcel.getStatus();
        if (previous == next) {
            if (requestedFacility != null && !requestedFacility.equals(parcel.getCurrentFacilityId())) {
                throw new InvalidTransition("a repeated status update cannot change the facility");
            }
            return ParcelResponse.from(parcel);
        }
        if (!ParcelStatusPolicy.allows(previous, next)) {
            throw new InvalidTransition(previous + " -> " + next + " is forbidden");
        }

        UUID facility = transitionFacility(parcel, next, requestedFacility);
        String location = facilities.location(facility);
        parcel.transitionTo(next, facility);
        long event = parcels.appendTransition(parcel, previous, auth.getName(), location, transitionKey,
                requestedFacility);
        notifications.parcelEvent(parcel.getClientUsername(), id, parcel.getTrackingNumber(), event, next,
                parcel.getUpdatedAt());
        return ParcelResponse.from(parcel);
    }

    private UUID transitionFacility(ParcelEntity parcel, ParcelStatus next, UUID requested) {
        UUID current = parcel.getCurrentFacilityId();
        UUID pickup = parcel.getDestinationPickupPointId();
        return switch (next) {
            case AT_WAREHOUSE -> {
                UUID warehouse = requested == null ? current : requested;
                if (warehouse == null) {
                    throw invalidFacility("an active warehouse is required");
                }
                facilities.requireActive(warehouse, FacilityType.WAREHOUSE);
                yield warehouse;
            }
            case AT_DESTINATION -> {
                if (requested == null) {
                    throw invalidFacility("choose the arrival facility");
                }
                var arrival = facilities.requireActive(requested, null);
                if (arrival.type() == FacilityType.PICKUP_POINT && !requested.equals(pickup)) {
                    throw invalidFacility("arrival at a pickup point must use the assigned destination pickup point");
                }
                yield requested;
            }
            case READY_FOR_PICKUP, DELIVERED -> {
                if (pickup == null || (requested != null && !requested.equals(pickup))) {
                    throw invalidFacility("an assigned destination pickup point is required");
                }
                facilities.requireActive(pickup, FacilityType.PICKUP_POINT);
                if (next == ParcelStatus.DELIVERED && !pickup.equals(current)) {
                    throw invalidFacility("the parcel must be at its assigned pickup point before delivery");
                }
                yield pickup;
            }
            case IN_TRANSIT, CUSTOMS, CANCELLED, REGISTERED -> {
                if (requested != null) {
                    throw invalidFacility("this transition keeps the last facility");
                }
                yield current;
            }
        };
    }

    private static ResponseStatusException invalidFacility(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    @PreAuthorize("hasRole('OPERATOR')")
    @Transactional
    public ParcelResponse updateDetails(UUID id, ParcelDetails details) {
        ParcelEntity parcel = parcels.lock(id).orElseThrow(ParcelService::missing);
        if (ParcelStatusPolicy.isClosed(parcel.getStatus())) {
            throw new InvalidTransition("closed parcel details cannot be changed");
        }
        facilities.requireActive(details.currentFacilityId(), null);
        facilities.requireActive(details.destinationPickupPointId(), FacilityType.PICKUP_POINT);
        parcel.updateDetails(details);
        return ParcelResponse.from(parcel);
    }

    @PreAuthorize("hasAnyRole('OPERATOR', 'ADMIN')")
    @Transactional
    public ParcelResponse finalizeDeliveryPrice(UUID id, DeliveryRoute route) {
        ParcelEntity parcel = parcels.lock(id).orElseThrow(ParcelService::missing);
        var saved = parcel.getDeliveryCharge();
        if (saved != null) {
            if (!saved.matches(route)) {
                throw new InvalidTransition("delivery price already finalized for another route");
            }
            return ParcelResponse.from(parcel);
        }
        if (parcel.getStatus() == ParcelStatus.CANCELLED || parcel.getWeightKg() == null) {
            throw new InvalidTransition("delivery price requires a weighed parcel that has not been cancelled");
        }
        var charge = tariffs.priceForFinalization(route, parcel.getWeightKg());
        parcel.finalizeDeliveryCharge(charge);
        notifications.deliveryPriceFinalized(parcel.getClientUsername(), id, parcel.getTrackingNumber(),
                charge.amount(), charge.currency(), charge.finalizedAt());
        return ParcelResponse.from(parcel);
    }

    private ParcelResponse insert(String owner, String marketplace, String externalTrackingNumber, String actor) {
        var parcel = new ParcelEntity(owner, marketplace.strip().toLowerCase(Locale.ROOT),
                externalTrackingNumber.toUpperCase(Locale.ROOT));
        long event;
        try {
            event = parcels.insert(parcel, actor);
        } catch (DataIntegrityViolationException ex) {
            if (ex.getCause() instanceof ConstraintViolationException violation
                    && "parcels_marketplace_external_key".equals(violation.getConstraintName())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "marketplace tracking number is already registered");
            }
            throw ex;
        }
        notifications.parcelEvent(owner, parcel.getId(), parcel.getTrackingNumber(), event, parcel.getStatus(),
                parcel.getCreatedAt());
        return ParcelResponse.from(parcel);
    }

    private static String ownerScope(Authentication auth) {
        return auth.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_CLIENT".equals(authority.getAuthority())) ? auth.getName() : "";
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "parcel not found");
    }
}
