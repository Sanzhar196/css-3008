package org.narxoz.facility;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.narxoz.config.AccountUsers;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@SecurityRequirement(name = "bearerAuth")
public class PersonalWarehouseController {
    private final AccountUsers users;
    private final FacilityService facilities;

    public PersonalWarehouseController(AccountUsers users, FacilityService facilities) {
        this.users = users;
        this.facilities = facilities;
    }

    @GetMapping("/api/v1/me/warehouse-address")
    @Operation(summary = "Get the signed-in client's warehouse address",
            description = "The customer code is returned even when no warehouse has been configured.")
    public PersonalWarehouse address(Authentication auth) {
        String code = users.customerCode(auth.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "client not found"));
        Address address = facilities.defaultChineseWarehouse()
                .map(facility -> Address.from(facility, code))
                .orElse(null);
        return new PersonalWarehouse(code, address);
    }

    public record PersonalWarehouse(String customerCode, Address address) {}

    public record Address(String countryCode, String province, String city, String streetAddress,
                          String postalCode, String recipient, String contactPhone) {
        static Address from(FacilityService.Facility facility, String customerCode) {
            WarehouseAddress details = facility.warehouseAddress();
            return new Address(details.countryCode(), details.province(), facility.city(), facility.address(),
                    details.postalCode(), details.recipient() + " (" + customerCode + ")", details.contactPhone());
        }
    }
}
