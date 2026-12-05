package org.narxoz.tariff;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import org.narxoz.tariff.Tariff.TariffView;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/delivery-tariffs")
@SecurityRequirement(name = "bearerAuth")
public class TariffController {
    private final TariffService tariffs;

    public TariffController(TariffService tariffs) {
        this.tariffs = tariffs;
    }

    @GetMapping
    public List<TariffView> list() {
        return tariffs.list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TariffView create(@Valid @RequestBody TariffInput input) {
        return tariffs.create(input);
    }

    @PutMapping("/{id}")
    public TariffView update(@PathVariable UUID id, @Valid @RequestBody TariffInput input) {
        return tariffs.update(id, input);
    }

    @PostMapping("/quote")
    public DeliveryCharge quote(@Valid @RequestBody QuoteInput input) {
        return tariffs.quote(input.route(), input.weightKg());
    }

    public record QuoteInput(@NotNull @Valid DeliveryRoute route,
                             @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 7, fraction = 3)
                             BigDecimal weightKg) {}
}
