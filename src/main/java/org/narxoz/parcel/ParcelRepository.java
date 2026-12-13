package org.narxoz.parcel;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Repository
public class ParcelRepository {
    private final EntityManager entities;
    private final JdbcTemplate jdbc;

    public ParcelRepository(EntityManager entities, JdbcTemplate jdbc) {
        this.entities = entities;
        this.jdbc = jdbc;
    }

    long insert(ParcelEntity parcel, String actor) {
        entities.persist(parcel);
        entities.flush();
        return jdbc.queryForObject("""
                INSERT INTO parcel_events (parcel_id, actor_username, from_status, to_status, occurred_at)
                VALUES (?, ?, NULL, ?, ?)
                RETURNING id
                """, Long.class, parcel.getId(), actor, parcel.getStatus().name(),
                OffsetDateTime.ofInstant(parcel.getCreatedAt(), ZoneOffset.UTC));
    }

    List<ParcelEntity> findPage(String owner, String tracking, ParcelStatus status, int offset, int limit) {
        return entities.createQuery("""
                SELECT p FROM ParcelEntity p
                WHERE (:owner = '' OR p.clientUsername = :owner)
                AND (:tracking = '' OR p.trackingNumber = :tracking OR p.externalTrackingNumber = :tracking)
                AND (:status IS NULL OR p.status = :status)
                ORDER BY p.createdAt DESC, p.id DESC
                """, ParcelEntity.class)
                .setParameter("owner", owner)
                .setParameter("tracking", tracking)
                .setParameter("status", status)
                .setFirstResult(offset)
                .setMaxResults(limit)
                .getResultList();
    }

    ParcelSummary summary(String owner) {
        return jdbc.queryForObject("""
                SELECT count(*) AS total,
                       count(*) FILTER (WHERE status NOT IN ('DELIVERED', 'CANCELLED')) AS active,
                       count(*) FILTER (WHERE status = 'DELIVERED') AS delivered
                FROM parcels
                WHERE (? = '' OR client_username = ?)
                """, (row, index) -> new ParcelSummary(
                row.getLong("total"), row.getLong("active"), row.getLong("delivered")), owner, owner);
    }

    Optional<ParcelEntity> find(UUID id, String owner) {
        return entities.createQuery("""
                SELECT p FROM ParcelEntity p WHERE p.id = :id AND (:owner = '' OR p.clientUsername = :owner)
                """, ParcelEntity.class)
                .setParameter("id", id)
                .setParameter("owner", owner)
                .getResultList().stream().findFirst();
    }

    Optional<ParcelEntity> findByTrackingNumber(String trackingNumber, String owner) {
        return entities.createQuery("""
                SELECT p FROM ParcelEntity p
                WHERE p.trackingNumber = :tracking AND (:owner = '' OR p.clientUsername = :owner)
                """, ParcelEntity.class)
                .setParameter("tracking", trackingNumber)
                .setParameter("owner", owner)
                .getResultList().stream().findFirst();
    }

    Optional<ParcelEntity> lock(UUID id) {
        return Optional.ofNullable(entities.find(ParcelEntity.class, id, LockModeType.PESSIMISTIC_WRITE));
    }

    List<ParcelEventResponse> history(UUID parcelId, boolean includeActor) {
        return jdbc.query("""
                SELECT id, from_status, to_status, occurred_at, facility_id, facility_location, actor_username
                FROM parcel_events WHERE parcel_id = ? ORDER BY occurred_at, id
                """, (row, index) -> {
                    String previous = row.getString("from_status");
                    return new ParcelEventResponse(row.getLong("id"),
                            previous == null ? null : ParcelStatus.valueOf(previous),
                            ParcelStatus.valueOf(row.getString("to_status")),
                            row.getObject("occurred_at", OffsetDateTime.class).toInstant(),
                            row.getObject("facility_id", UUID.class), row.getString("facility_location"),
                            includeActor ? row.getString("actor_username") : null);
                }, parcelId);
    }

    Optional<AppliedTransition> appliedTransition(UUID parcelId, UUID transitionKey) {
        return jdbc.query("""
                SELECT to_status, requested_facility_id FROM parcel_events
                WHERE parcel_id = ? AND transition_key = ?
                """, row -> row.next() ? Optional.of(new AppliedTransition(
                ParcelStatus.valueOf(row.getString("to_status")),
                row.getObject("requested_facility_id", UUID.class))) : Optional.empty(), parcelId, transitionKey);
    }

    long appendTransition(ParcelEntity parcel, ParcelStatus previous, String actor, String location,
                          UUID transitionKey, UUID requestedFacilityId) {
        return jdbc.queryForObject("""
                INSERT INTO parcel_events (parcel_id, actor_username, from_status, to_status, occurred_at,
                    facility_id, facility_location, transition_key, requested_facility_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING id
                """, Long.class, parcel.getId(), actor, previous.name(), parcel.getStatus().name(),
                OffsetDateTime.ofInstant(parcel.getUpdatedAt(), ZoneOffset.UTC), parcel.getCurrentFacilityId(),
                location, transitionKey, requestedFacilityId);
    }

    record AppliedTransition(ParcelStatus status, UUID requestedFacilityId) {}

    Optional<String> activeClientId(String identifier, boolean byCode) {
        String code = byCode ? identifier : null;
        String legacy = byCode ? null : identifier.toLowerCase(Locale.ROOT);
        return jdbc.query("""
                SELECT username FROM posttrack_account
                WHERE role = 'CLIENT' AND active AND
                    (username = ? OR (email IS NOT NULL AND lower(email COLLATE "C") = ?) OR customer_code = ?)
                FOR SHARE
                """, rows -> rows.next() ? Optional.of(rows.getString("username")) : Optional.empty(),
                legacy, legacy, code);
    }
}
