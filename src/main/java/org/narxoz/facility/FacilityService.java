package org.narxoz.facility;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class FacilityService {
    private final JdbcTemplate jdbc;

    public FacilityService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @PreAuthorize("hasAnyRole('OPERATOR', 'ADMIN')")
    public List<Facility> list(boolean includeInactive) {
        return jdbc.query("""
                SELECT id, code, type, name, city, address, active
                FROM facilities WHERE active OR ? ORDER BY code
                """, (rows, index) -> read(rows), includeInactive);
    }

    @PreAuthorize("hasRole('ADMIN')")
    public Facility create(String code, FacilityType type, String name, String city, String address) {
        Facility facility = new Facility(UUID.randomUUID(), code.toUpperCase(Locale.ROOT),
                type, name.strip(), city.strip(), address.strip(), true);
        int inserted = jdbc.update("""
                INSERT INTO facilities (id, code, type, name, city, address)
                VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (code) DO NOTHING
                """, facility.id(), facility.code(), type.name(), facility.name(), facility.city(), facility.address());
        if (inserted == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "facility code is already registered");
        }
        return facility;
    }

    @PreAuthorize("hasRole('ADMIN')")
    public Facility update(UUID id, String name, String city, String address, boolean active) {
        Facility facility = jdbc.query("""
                UPDATE facilities SET name = ?, city = ?, address = ?, active = ?
                WHERE id = ? RETURNING id, code, type, name, city, address, active
                """, rows -> rows.next() ? read(rows) : null, name.strip(), city.strip(), address.strip(), active, id);
        if (facility == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "facility not found");
        }
        return facility;
    }

    /** Called inside the parcel write transaction to keep the facility active through assignment. */
    public Facility requireActive(UUID id, FacilityType requiredType) {
        if (id == null) {
            return null;
        }
        Facility facility = jdbc.query("""
                SELECT id, code, type, name, city, address, active
                FROM facilities WHERE id = ? AND active FOR SHARE
                """, rows -> rows.next() ? read(rows) : null, id);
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
        return jdbc.query("""
                SELECT id, code, type, name, city, address, active
                FROM facilities WHERE id = ? FOR SHARE
                """, rows -> rows.next() ? read(rows).location() : null, id);
    }

    private static Facility read(ResultSet rows) throws SQLException {
        return new Facility(rows.getObject("id", UUID.class), rows.getString("code"),
                FacilityType.valueOf(rows.getString("type")), rows.getString("name"), rows.getString("city"),
                rows.getString("address"), rows.getBoolean("active"));
    }

    public record Facility(UUID id, String code, FacilityType type, String name, String city, String address,
                           boolean active) {
        public String location() {
            return code + " · " + name + " · " + city + ", " + address;
        }
    }
}
