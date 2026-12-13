package org.narxoz.parcel;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.narxoz.config.AccountCredentials;
import org.narxoz.config.AccountUsers;
import org.narxoz.tariff.DeliveryRoute;
import org.springframework.http.HttpStatus;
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
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

@RestController
@RequestMapping("/api/v1/parcels")
@Tag(name = "Parcels")
@SecurityRequirement(name = "bearerAuth")
public class ParcelController {
    private static final String MARKETPLACE_PATTERN = "[A-Za-z0-9][A-Za-z0-9 ._-]{0,63}";
    private static final String TRACKING_PATTERN = "[A-Za-z0-9][A-Za-z0-9._/-]{0,63}";
    private final ParcelService parcels;

    public ParcelController(ParcelService parcels) {
        this.parcels = parcels;
    }

    @PostMapping
    @Operation(summary = "Register a parcel for the signed-in client")
    public ResponseEntity<ParcelResponse> register(@Valid @RequestBody ClientRegistration body,
                                                    Authentication auth) {
        return created(parcels.register(auth, body.marketplace(), body.externalTrackingNumber()));
    }

    @PostMapping("/on-behalf")
    @Operation(summary = "Register a parcel for a client", description = "Requires OPERATOR.")
    public ResponseEntity<ParcelResponse> registerForClient(@Valid @RequestBody OperatorRegistration body,
                                                             Authentication auth) {
        List<String> identifiers = Stream.of(body.clientCode(), body.clientEmail(), body.clientUsername())
                .filter(Objects::nonNull).toList();
        if (identifiers.size() != 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "provide one client identifier");
        }
        return created(parcels.registerForClient(auth, identifiers.getFirst(), body.clientCode() != null, body.marketplace(),
                body.externalTrackingNumber()));
    }

    @GetMapping
    @Operation(summary = "List or search a page of parcels",
            description = "Zero-based page, size 1–100. X-Has-Next-Page indicates whether more results match. Clients see only their own parcels.")
    public ResponseEntity<List<ParcelResponse>> list(@RequestParam(required = false) String trackingNumber,
                                                     @RequestParam(required = false) ParcelStatus status,
                                                     @RequestParam(defaultValue = "0") int page,
                                                     @RequestParam(defaultValue = "20") int size,
                                                     Authentication auth) {
        var result = parcels.list(auth, trackingNumber, status, page, size);
        return ResponseEntity.ok().header("X-Has-Next-Page", Boolean.toString(result.hasNext())).body(result.items());
    }

    @GetMapping("/summary")
    @Operation(summary = "Count visible parcels across all pages and statuses")
    public ParcelSummary summary(Authentication auth) {
        return parcels.summary(auth);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Read a parcel", description = "Returns 404 for parcels outside the client's scope.")
    public ParcelResponse get(@PathVariable UUID id, Authentication auth) {
        return parcels.get(auth, id);
    }

    @GetMapping("/{id}/history")
    @Operation(summary = "Read tracking history", description = "Returns events in chronological order. Clients see only their own history.")
    public List<ParcelEventResponse> history(@PathVariable UUID id, Authentication auth) {
        return parcels.history(auth, id);
    }

    @GetMapping("/{id}/transitions")
    @Operation(summary = "List allowed next statuses", description = "Requires OPERATOR.")
    public List<ParcelStatus> transitions(@PathVariable UUID id) {
        return parcels.availableTransitions(id);
    }

    @PutMapping("/{id}/status")
    @Operation(summary = "Update parcel status",
            description = "Requires OPERATOR. An optional UUID Idempotency-Key makes retries safe. Invalid transitions return 409.")
    public ParcelResponse changeStatus(@PathVariable UUID id, @Valid @RequestBody StatusUpdate update,
                                       @RequestHeader(name = "Idempotency-Key", required = false) UUID transitionKey,
                                       Authentication auth) {
        return parcels.changeStatus(auth, id, update.status(), update.facilityId(), transitionKey);
    }

    @PutMapping("/{id}/details")
    @Operation(summary = "Update parcel details and facility assignments", description = "Requires OPERATOR.")
    public ParcelResponse updateDetails(@PathVariable UUID id, @Valid @RequestBody ParcelDetails details) {
        return parcels.updateDetails(id, details);
    }

    @PutMapping("/{id}/delivery-price")
    @Operation(summary = "Finalize a weighed parcel's delivery charge")
    public ParcelResponse finalizeDeliveryPrice(@PathVariable UUID id, @Valid @RequestBody DeliveryRoute route) {
        return parcels.finalizeDeliveryPrice(id, route);
    }

    private static ResponseEntity<ParcelResponse> created(ParcelResponse parcel) {
        return ResponseEntity.created(URI.create("/api/v1/parcels/" + parcel.id())).body(parcel);
    }

    public record ClientRegistration(
            @NotBlank @Pattern(regexp = MARKETPLACE_PATTERN) String marketplace,
            @NotBlank @Pattern(regexp = TRACKING_PATTERN) String externalTrackingNumber) {}

    public record StatusUpdate(@NotNull ParcelStatus status, UUID facilityId) {}

    public record OperatorRegistration(
            @Pattern(regexp = AccountUsers.CUSTOMER_CODE_PATTERN) String clientCode,
            @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9_.-]{2,31}") String clientUsername,
            @Email @Size(max = AccountCredentials.EMAIL_MAX)
            @Pattern(regexp = AccountCredentials.EMAIL_PATTERN) String clientEmail,
            @NotBlank @Pattern(regexp = MARKETPLACE_PATTERN) String marketplace,
            @NotBlank @Pattern(regexp = TRACKING_PATTERN) String externalTrackingNumber) {
        public OperatorRegistration {
            clientEmail = AccountCredentials.normalizeEmail(clientEmail);
            clientCode = clientCode == null ? null : clientCode.strip().toUpperCase(Locale.ROOT);
        }
    }
}
