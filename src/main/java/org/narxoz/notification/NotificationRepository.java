package org.narxoz.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Repository
public class NotificationRepository {
    private final EntityManager entities;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public NotificationRepository(EntityManager entities, JdbcTemplate jdbc, ObjectMapper json) {
        this.entities = entities;
        this.jdbc = jdbc;
        this.json = json;
    }

    void insert(String recipient, UUID parcel, NotificationType type, Map<String, String> params,
                Instant createdAt, String eventReference) {
        jdbc.update("""
                INSERT INTO notifications
                    (id, recipient_account_id, parcel_id, type, message_key, message_params, created_at, event_reference)
                VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?)
                ON CONFLICT (event_reference) DO NOTHING
                """, UUID.randomUUID(), recipient, parcel, type.name(), type.messageKey(), json.valueToTree(params).toString(),
                OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC), eventReference);
    }

    List<NotificationEntity> list(String recipient, int offset, int limit) {
        return entities.createQuery("""
                SELECT n FROM NotificationEntity n WHERE n.recipientAccountId = :recipient
                ORDER BY n.createdAt DESC, n.id DESC
                """, NotificationEntity.class)
                .setParameter("recipient", recipient)
                .setFirstResult(offset)
                .setMaxResults(limit)
                .getResultList();
    }

    long unreadCount(String recipient) {
        return entities.createQuery("""
                SELECT count(n) FROM NotificationEntity n WHERE n.recipientAccountId = :recipient AND n.read = false
                """, Long.class)
                .setParameter("recipient", recipient)
                .getSingleResult();
    }

    boolean markRead(String recipient, UUID id) {
        return jdbc.update("""
                UPDATE notifications SET is_read = TRUE, read_at = COALESCE(read_at, statement_timestamp())
                WHERE recipient_account_id = ? AND id = ?
                """, recipient, id) == 1;
    }

    void markAllRead(String recipient) {
        jdbc.update("""
                UPDATE notifications SET is_read = TRUE, read_at = statement_timestamp()
                WHERE recipient_account_id = ? AND NOT is_read
                """, recipient);
    }
}
