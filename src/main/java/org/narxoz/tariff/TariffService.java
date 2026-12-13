package org.narxoz.tariff;

import org.hibernate.exception.ConstraintViolationException;
import org.narxoz.tariff.Tariff.TariffView;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

@Service
public class TariffService {
    private final TariffRepository tariffs;

    TariffService(TariffRepository tariffs) {
        this.tariffs = tariffs;
    }

    @PreAuthorize("hasRole('ADMIN')")
    @Transactional(readOnly = true)
    public List<TariffView> list() {
        return tariffs.list().stream().map(Tariff::view).toList();
    }

    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public TariffView create(TariffInput input) {
        Tariff tariff = new Tariff(input);
        try {
            tariffs.insert(tariff);
        } catch (DataIntegrityViolationException ex) {
            throw translate(ex);
        }
        return tariff.view();
    }

    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public TariffView update(UUID id, TariffInput input) {
        Tariff tariff = tariffs.lock(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "tariff not found"));
        tariff.update(input);
        try {
            tariffs.flush();
        } catch (DataIntegrityViolationException ex) {
            throw translate(ex);
        }
        return tariff.view();
    }

    @PreAuthorize("hasAnyRole('CLIENT', 'OPERATOR', 'ADMIN')")
    @Transactional(readOnly = true)
    public DeliveryCharge quote(DeliveryRoute route, BigDecimal weightKg) {
        return DeliveryCharge.priced(active(route, false), weightKg, null);
    }

    @PreAuthorize("hasAnyRole('OPERATOR', 'ADMIN')")
    @Transactional(propagation = Propagation.MANDATORY)
    public DeliveryCharge priceForFinalization(DeliveryRoute route, BigDecimal weightKg) {
        TariffView tariff = active(route, true);
        return DeliveryCharge.priced(tariff, weightKg, Instant.now().truncatedTo(ChronoUnit.MICROS));
    }

    private TariffView active(DeliveryRoute route, boolean lock) {
        return tariffs.active(route, lock).map(Tariff::view)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no active tariff for route"));
    }

    private static RuntimeException translate(DataIntegrityViolationException ex) {
        if (ex.getCause() instanceof ConstraintViolationException violation
                && "delivery_tariffs_active_route_idx".equals(violation.getConstraintName())) {
            return new ResponseStatusException(HttpStatus.CONFLICT, "an active tariff already exists for route", ex);
        }
        return ex;
    }
}
