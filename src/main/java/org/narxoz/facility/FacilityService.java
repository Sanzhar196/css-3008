package org.narxoz.facility;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
public class FacilityService {
    private static final String COLUMNS = """
            id, code, type, name, city, address, active, country_code, province, postal_code, recipient,
            contact_phone, default_chinese_warehouse
            """;
    private static final WarehouseAddress EMPTY_ADDRESS = new WarehouseAddress(null, null, null, null, null, false);
    private final JdbcTemplate jdbc;

    public FacilityService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @PreAuthorize("hasAnyRole('OPERATOR', 'ADMIN')")
    public List<Facility> list(boolean includeInactive) {
        return jdbc.query("SELECT " + COLUMNS + " FROM facilities WHERE active OR ? ORDER BY code",
                (rows, index) -> read(rows), includeInactive);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public Facility create(String code, FacilityType type, String name, String city, String address,
                           WarehouseAddress warehouse) {
        UUID id = UUID.randomUUID();
        WarehouseAddress details = warehouse == null ? EMPTY_ADDRESS : warehouse;
        if (details.defaultChineseWarehouse()) {
            lockWarehouseSettings();
        }
        prepareAddress(id, type, true, details);
        Facility created = jdbc.query("""
                INSERT INTO facilities (id, code, type, name, city, address, country_code, province,
                    postal_code, recipient, contact_phone, default_chinese_warehouse)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (code) DO NOTHING RETURNING
                """ + COLUMNS, FacilityService::one, id, code.toUpperCase(Locale.ROOT), type.name(), name.strip(),
                city.strip(), address.strip(), details.countryCode(), details.province(), details.postalCode(),
                details.recipient(), details.contactPhone(), details.defaultChineseWarehouse());
        if (created == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "facility code is already registered");
        }
        return created;
    }

    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public Facility update(UUID id, String name, String city, String address, boolean active, WarehouseAddress warehouse) {
        lockWarehouseSettings();
        Facility current = jdbc.query("SELECT " + COLUMNS + " FROM facilities WHERE id = ?", FacilityService::one, id);
        if (current == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "facility not found");
        }
        WarehouseAddress details = warehouse == null ? current.warehouseAddress() : warehouse;
        if (warehouse != null) {
            prepareAddress(id, current.type(), active, warehouse);
        }
        return jdbc.query("""
                UPDATE facilities SET name = ?, city = ?, address = ?, active = ?, country_code = ?, province = ?,
                    postal_code = ?, recipient = ?, contact_phone = ?, default_chinese_warehouse = ?
                WHERE id = ? RETURNING
                """ + COLUMNS, FacilityService::one, name.strip(), city.strip(), address.strip(), active,
                details.countryCode(), details.province(), details.postalCode(), details.recipient(),
                details.contactPhone(), active && details.defaultChineseWarehouse(), id);
    }

    @PreAuthorize("hasRole('CLIENT')")
    public Optional<Facility> defaultChineseWarehouse() {
        return Optional.ofNullable(jdbc.query("SELECT " + COLUMNS + " FROM facilities WHERE default_chinese_warehouse",
                FacilityService::one));
    }

    private void prepareAddress(UUID id, FacilityType type, boolean active, WarehouseAddress address) {
        if (type != FacilityType.WAREHOUSE && (address.hasDetails() || address.defaultChineseWarehouse())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "warehouse address requires a warehouse");
        }
        if (!address.defaultChineseWarehouse()) {
            return;
        }
        if (!active || !"CN".equals(address.countryCode()) || address.province() == null
                || address.postalCode() == null || !address.postalCode().matches("[0-9]{6}")
                || address.recipient() == null || address.contactPhone() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "default Chinese warehouse needs a complete address");
        }
        jdbc.update("UPDATE facilities SET default_chinese_warehouse = FALSE WHERE default_chinese_warehouse AND id <> ?", id);
    }

    private void lockWarehouseSettings() {
        jdbc.execute("SELECT pg_advisory_xact_lock(18374563)");
    }

    private static Facility one(ResultSet rows) throws SQLException {
        return rows.next() ? read(rows) : null;
    }

    /** Called inside the parcel write transaction to keep the facility active through assignment. */
    public Facility requireActive(UUID id, FacilityType requiredType) {
        if (id == null) {
            return null;
        }
        Facility facility = jdbc.query("SELECT " + COLUMNS + " FROM facilities WHERE id = ? AND active FOR SHARE",
                FacilityService::one, id);
        if (facility == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "facility must exist and be active");
        }
        if (requiredType != null && facility.type() != requiredType) {
            String message = requiredType == FacilityType.PICKUP_POINT
                    ? "destination facility must be a pickup point" : "facility must be a warehouse";
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
        }
        return facility;
    }

    public String location(UUID id) {
        if (id == null) {
            return null;
        }
        return jdbc.query("SELECT " + COLUMNS + " FROM facilities WHERE id = ? FOR SHARE",
                rows -> rows.next() ? read(rows).location() : null, id);
    }

    private static Facility read(ResultSet rows) throws SQLException {
        return new Facility(rows.getObject("id", UUID.class), rows.getString("code"),
                FacilityType.valueOf(rows.getString("type")), rows.getString("name"), rows.getString("city"),
                rows.getString("address"), rows.getBoolean("active"),
                new WarehouseAddress(rows.getString("country_code"), rows.getString("province"),
                        rows.getString("postal_code"), rows.getString("recipient"), rows.getString("contact_phone"),
                        rows.getBoolean("default_chinese_warehouse")));
    }

    public record Facility(UUID id, String code, FacilityType type, String name, String city, String address,
                           boolean active, WarehouseAddress warehouseAddress) {
        public String location() {
            return code + " · " + name + " · " + city + ", " + address;
        }
    }
}
