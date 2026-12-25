package com.iam.notification;

import com.iam.common.crypto.SecretCipher;
import com.iam.common.persistence.Ids;
import com.iam.common.tenancy.SystemTransactional;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Mail that has been decided on but not yet accepted by the mail server. */
@Component
class Outbox {

    /** Nobody expects a message any more by then, and most links in it have expired. */
    private static final Duration LIFETIME = Duration.ofHours(24);

    /** @param attempt counts from one */
    record Claimed(UUID id, byte[] content, int attempt) {}

    private final JdbcClient jdbc;
    private final SecretCipher cipher;
    private final JsonMapper json;

    Outbox(JdbcClient jdbc, SecretCipher cipher, JsonMapper json) {
        this.jdbc = jdbc;
        this.cipher = cipher;
        this.json = json;
    }

    /** Takes part in the caller's transaction: if that is rolled back, there is nothing to send. */
    UUID add(MailMessage message) {
        UUID id = Ids.next();
        jdbc.sql("INSERT INTO outgoing_mail (id, content) VALUES (:id, :content)")
                .param("id", id)
                .param("content", cipher.encrypt(json.writeValueAsBytes(message), context(id)))
                .update();
        return id;
    }

    /**
     * Reserves a message for one attempt. The next one is scheduled before this one is made, so a process that dies
     * while sending delays the message instead of losing it.
     *
     * @param id a particular message, or null for whichever is due first
     */
    @SystemTransactional
    public Optional<Claimed> claim(UUID id) {
        return jdbc.sql("""
                        UPDATE outgoing_mail SET attempts = attempts + 1,
                            next_attempt_at = now() + least(interval '30 seconds' * power(2, attempts), interval '1 hour')
                        WHERE id = (SELECT id FROM outgoing_mail
                                    WHERE next_attempt_at <= now() AND (cast(:id AS uuid) IS NULL OR id = :id)
                                    ORDER BY next_attempt_at LIMIT 1 FOR UPDATE SKIP LOCKED)
                        RETURNING id, content, attempts
                        """)
                .param("id", id)
                .query((rs, n) ->
                        new Claimed(rs.getObject("id", UUID.class), rs.getBytes("content"), rs.getInt("attempts")))
                .optional();
    }

    MailMessage open(Claimed mail) {
        return json.readValue(cipher.decrypt(mail.content(), context(mail.id())), MailMessage.class);
    }

    @SystemTransactional
    public void remove(UUID id) {
        jdbc.sql("DELETE FROM outgoing_mail WHERE id = :id").param("id", id).update();
    }

    @SystemTransactional
    public int removeExpired() {
        return jdbc.sql("DELETE FROM outgoing_mail WHERE created_at < now() - make_interval(secs => :seconds)")
                .param("seconds", LIFETIME.toSeconds())
                .update();
    }

    private static String context(UUID id) {
        return "mail:" + id;
    }
}
