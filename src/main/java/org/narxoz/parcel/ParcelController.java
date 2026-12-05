package org.narxoz.parcel;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/parcels")
public class ParcelController {
    private static final String MARKETPLACE_PATTERN = "[A-Za-z0-9][A-Za-z0-9 ._-]{0,63}";
    private static final String TRACKING_PATTERN = "[A-Za-z0-9][A-Za-z0-9._/-]{0,63}";
    private final ParcelService parcels;

    public ParcelController(ParcelService parcels) {
        this.parcels = parcels;
    }

    @PostMapping
    public ResponseEntity<ParcelResponse> register(@Valid @RequestBody ClientRegistration body,
                                                    Authentication auth) {
        return created(parcels.register(auth, body.marketplace(), body.externalTrackingNumber()));
    }

    @PostMapping("/on-behalf")
    public ResponseEntity<ParcelResponse> registerForClient(@Valid @RequestBody OperatorRegistration body,
                                                             Authentication auth) {
        return created(parcels.registerForClient(auth, body.clientUsername(), body.marketplace(),
                body.externalTrackingNumber()));
    }

    @GetMapping
    public List<ParcelResponse> list(@RequestParam(required = false) String trackingNumber, Authentication auth) {
        return parcels.list(auth, trackingNumber);
    }

    @GetMapping("/{id}")
    public ParcelResponse get(@PathVariable UUID id, Authentication auth) {
        return parcels.get(auth, id);
    }

    @GetMapping("/{id}/history")
    public List<ParcelEventResponse> history(@PathVariable UUID id, Authentication auth) {
        return parcels.history(auth, id);
    }

    @GetMapping("/{id}/transitions")
    public List<ParcelStatus> transitions(@PathVariable UUID id) {
        return parcels.availableTransitions(id);
    }

    @PutMapping("/{id}/status")
    public ParcelResponse changeStatus(@PathVariable UUID id, @Valid @RequestBody StatusUpdate update,
                                       @RequestHeader(name = "Idempotency-Key", required = false) UUID transitionKey,
                                       Authentication auth) {
        return parcels.changeStatus(auth, id, update.status(), update.facilityId(), transitionKey);
    }

    @PutMapping("/{id}/details")
    public ParcelResponse updateDetails(@PathVariable UUID id, @Valid @RequestBody ParcelDetails details) {
        return parcels.updateDetails(id, details);
    }

    private static ResponseEntity<ParcelResponse> created(ParcelResponse parcel) {
        return ResponseEntity.created(URI.create("/api/v1/parcels/" + parcel.id())).body(parcel);
    }

    public record ClientRegistration(
            @NotBlank @Pattern(regexp = MARKETPLACE_PATTERN) String marketplace,
            @NotBlank @Pattern(regexp = TRACKING_PATTERN) String externalTrackingNumber) {}

    public record StatusUpdate(@NotNull ParcelStatus status, UUID facilityId) {}

    public record OperatorRegistration(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9_.-]{2,31}") String clientUsername,
            @NotBlank @Pattern(regexp = MARKETPLACE_PATTERN) String marketplace,
            @NotBlank @Pattern(regexp = TRACKING_PATTERN) String externalTrackingNumber) {}
}
