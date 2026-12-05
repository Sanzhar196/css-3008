package org.narxoz.parcel;

import org.hibernate.exception.ConstraintViolationException;
import org.narxoz.facility.FacilityService;
import org.narxoz.facility.FacilityType;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class ParcelService {
    private final ParcelRepository parcels;
    private final FacilityService facilities;

    public ParcelService(ParcelRepository parcels, FacilityService facilities) {
        this.parcels = parcels;
        this.facilities = facilities;
    }

    @PreAuthorize("hasRole('CLIENT')")
    @Transactional
    public ParcelResponse register(Authentication auth, String marketplace, String externalTrackingNumber) {
        return insert(auth.getName(), marketplace, externalTrackingNumber, auth.getName());
    }

    @PreAuthorize("hasRole('OPERATOR')")
    @Transactional
    public ParcelResponse registerForClient(Authentication auth, String clientUsername, String marketplace,
                                            String externalTrackingNumber) {
        String owner = clientUsername.toLowerCase(Locale.ROOT);
        if (!parcels.activeClientExists(owner)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "client must exist and be active");
        }
        return insert(owner, marketplace, externalTrackingNumber, auth.getName());
    }

    @PreAuthorize("hasAnyRole('CLIENT', 'OPERATOR', 'ADMIN')")
    @Transactional(readOnly = true)
    public List<ParcelResponse> list(Authentication auth, String trackingNumber) {
        String tracking = trackingNumber == null ? "" : trackingNumber.strip().toUpperCase(Locale.ROOT);
        if (tracking.length() > 64) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "tracking number must not exceed 64 characters");
        }
        return parcels.findAll(ownerScope(auth), tracking).stream().map(ParcelResponse::from).toList();
    }

    @PreAuthorize("hasAnyRole('CLIENT', 'OPERATOR', 'ADMIN')")
    @Transactional(readOnly = true)
    public ParcelResponse get(Authentication auth, UUID id) {
        return parcels.find(id, ownerScope(auth)).map(ParcelResponse::from)
                .orElseThrow(ParcelService::missing);
    }

    @PreAuthorize("hasRole('OPERATOR')")
    @Transactional
    public ParcelResponse updateDetails(UUID id, ParcelDetails details) {
        ParcelEntity parcel = parcels.lock(id).orElseThrow(ParcelService::missing);
        facilities.requireActive(details.currentFacilityId(), null);
        facilities.requireActive(details.destinationPickupPointId(), FacilityType.PICKUP_POINT);
        parcel.updateDetails(details);
        return ParcelResponse.from(parcel);
    }

    private ParcelResponse insert(String owner, String marketplace, String externalTrackingNumber, String actor) {
        var parcel = new ParcelEntity(owner, marketplace.strip().toLowerCase(Locale.ROOT),
                externalTrackingNumber.toUpperCase(Locale.ROOT));
        try {
            parcels.insert(parcel, actor);
        } catch (DataIntegrityViolationException ex) {
            if (ex.getCause() instanceof ConstraintViolationException violation
                    && "parcels_marketplace_external_key".equals(violation.getConstraintName())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "marketplace tracking number is already registered");
            }
            throw ex;
        }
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
