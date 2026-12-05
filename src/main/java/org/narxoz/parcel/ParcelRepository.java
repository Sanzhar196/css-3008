package org.narxoz.parcel;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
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

    void insert(ParcelEntity parcel, String actor) {
        entities.persist(parcel);
        entities.flush();
        jdbc.update("""
                INSERT INTO parcel_events (parcel_id, actor_username, from_status, to_status, occurred_at)
                VALUES (?, ?, NULL, ?, ?)
                """, parcel.getId(), actor, parcel.getStatus().name(),
                OffsetDateTime.ofInstant(parcel.getCreatedAt(), ZoneOffset.UTC));
    }

    List<ParcelEntity> findAll(String owner, String tracking) {
        return entities.createQuery("""
                SELECT p FROM ParcelEntity p
                WHERE (:owner = '' OR p.clientUsername = :owner)
                AND (:tracking = '' OR p.trackingNumber = :tracking OR p.externalTrackingNumber = :tracking)
                ORDER BY p.createdAt DESC, p.id DESC
                """, ParcelEntity.class)
                .setParameter("owner", owner)
                .setParameter("tracking", tracking)
                .getResultList();
    }

    Optional<ParcelEntity> find(UUID id, String owner) {
        return entities.createQuery("""
                SELECT p FROM ParcelEntity p WHERE p.id = :id AND (:owner = '' OR p.clientUsername = :owner)
                """, ParcelEntity.class)
                .setParameter("id", id)
                .setParameter("owner", owner)
                .getResultList().stream().findFirst();
    }

    Optional<ParcelEntity> lock(UUID id) {
        return Optional.ofNullable(entities.find(ParcelEntity.class, id, LockModeType.PESSIMISTIC_WRITE));
    }

    boolean activeClientExists(String username) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM posttrack_account WHERE username = ? AND role = 'CLIENT' AND active
                )
                """, Boolean.class, username));
    }
}
