package org.narxoz.facility;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/facilities")
@Tag(name = "Facilities")
@SecurityRequirement(name = "bearerAuth")
public class FacilityController {
    private final FacilityService facilities;

    public FacilityController(FacilityService facilities) {
        this.facilities = facilities;
    }

    @GetMapping
    @Operation(summary = "List facilities", description = "Operators see active facilities. Admins also see inactive ones.")
    public List<FacilityService.Facility> list(Authentication auth) {
        return facilities.list(auth.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority())));
    }

    @PostMapping
    @Operation(summary = "Create a warehouse or pickup point", description = "Requires ADMIN.")
    @ResponseStatus(HttpStatus.CREATED)
    public FacilityService.Facility create(@Valid @RequestBody CreateFacility body) {
        return facilities.create(body.code(), body.type(), body.name(), body.city(), body.address(), body.warehouseAddress());
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update facility details or availability", description = "Requires ADMIN. The code and type are fixed.")
    public FacilityService.Facility update(@PathVariable UUID id, @Valid @RequestBody UpdateFacility body) {
        return facilities.update(id, body.name(), body.city(), body.address(), body.active(), body.warehouseAddress());
    }

    public record CreateFacility(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9-]{1,23}") String code,
            @NotNull FacilityType type,
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Size(max = 100) String city,
            @NotBlank @Size(max = 250) String address,
            @Valid WarehouseAddress warehouseAddress) {}

    public record UpdateFacility(
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Size(max = 100) String city,
            @NotBlank @Size(max = 250) String address,
            @NotNull Boolean active,
            @Valid WarehouseAddress warehouseAddress) {}
}
