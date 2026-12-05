package org.narxoz.tariff;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
class TariffRepository {
    private final EntityManager entities;

    TariffRepository(EntityManager entities) {
        this.entities = entities;
    }

    List<Tariff> list() {
        return entities.createQuery("""
                SELECT t FROM Tariff t ORDER BY t.route.originCountry, t.route.destinationCountry, t.name, t.id
                """, Tariff.class).getResultList();
    }

    Optional<Tariff> lock(UUID id) {
        return Optional.ofNullable(entities.find(Tariff.class, id, LockModeType.PESSIMISTIC_WRITE));
    }

    Optional<Tariff> active(DeliveryRoute route, boolean lock) {
        return entities.createQuery("""
                SELECT t FROM Tariff t WHERE t.route.originCountry = :origin
                 AND t.route.destinationCountry = :destination AND t.active = true
                """, Tariff.class)
                .setParameter("origin", route.originCountry())
                .setParameter("destination", route.destinationCountry())
                .setLockMode(lock ? LockModeType.PESSIMISTIC_READ : LockModeType.NONE)
                .getResultList().stream().findFirst();
    }

    void insert(Tariff tariff) {
        entities.persist(tariff);
        flush();
    }

    void flush() {
        entities.flush();
    }
}
