package com.iam.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.iam.support.IntegrationTest;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

class MailDispatcherIT extends IntegrationTest {

    @Autowired
    private MailDispatcher dispatcher;

    @Autowired
    private Outbox outbox;

    @Autowired
    private TransactionTemplate transaction;

    private static MailMessage message(String to) {
        return new MailMessage(
                to, "Subject", List.of("Hello"), "Open", "https://id.example.test/#token=secret", "Footnote");
    }

    private static Optional<Integer> attempts(UUID id) {
        return DATABASE.sql("SELECT attempts FROM outgoing_mail WHERE id = :id")
                .param("id", id)
                .query(Integer.class)
                .optional();
    }

    private static void makeDue(UUID id) {
        DATABASE.sql("UPDATE outgoing_mail SET next_attempt_at = now() - interval '1 day' WHERE id = :id")
                .param("id", id)
                .update();
    }

    @Test
    void keepsMailUntilTheServerAcceptsIt() {
        String address = randomEmail();
        mailbox.refuse(address);
        UUID id = outbox.add(message(address));

        dispatcher.sendNow(new MailDispatcher.Added(id));
        await().until(() -> attempts(id).orElseThrow() > 0);
        assertThat(mailbox.sentTo(address)).isEmpty();

        mailbox.accept(address);
        makeDue(id);
        dispatcher.sendDue();

        assertThat(mailbox.await(address, "Subject").token()).isEqualTo("secret");
        await().until(() -> attempts(id).isEmpty());
        assertThat(mailbox.sentTo(address)).hasSize(1);
    }

    @Test
    void waitsLongerAfterEveryFailure() {
        UUID id = outbox.add(message(randomEmail()));
        DATABASE.sql("UPDATE outgoing_mail SET attempts = 3 WHERE id = :id")
                .param("id", id)
                .update();

        assertThat(outbox.claim(id))
                .hasValueSatisfying(mail -> assertThat(mail.attempt()).isEqualTo(4));
        assertThat(outbox.claim(id)).as("reserved for the attempt under way").isEmpty();
        assertThat(DATABASE.sql(
                                "SELECT next_attempt_at BETWEEN now() + interval '3 minutes' AND now() + interval '5 minutes' FROM outgoing_mail WHERE id = :id")
                        .param("id", id)
                        .query(Boolean.class)
                        .single())
                .isTrue();
        outbox.remove(id);
    }

    @Test
    void mailOfARolledBackTransactionIsNeverSent() {
        UUID id = transaction.execute(status -> {
            status.setRollbackOnly();
            return outbox.add(message(randomEmail()));
        });

        assertThat(attempts(id)).isEmpty();
    }

    @Test
    void storesNothingReadable() {
        String address = randomEmail();
        UUID id = outbox.add(message(address));

        byte[] content = DATABASE.sql("SELECT content FROM outgoing_mail WHERE id = :id")
                .param("id", id)
                .query(byte[].class)
                .single();

        assertThat(new String(content, StandardCharsets.ISO_8859_1)).doesNotContain(address, "secret");
        outbox.remove(id);
    }

    @Test
    void unreadableMailDoesNotHoldUpTheRest() {
        UUID broken = outbox.add(message(randomEmail()));
        DATABASE.sql("UPDATE outgoing_mail SET content = 'garbage' WHERE id = :id")
                .param("id", broken)
                .update();
        makeDue(broken);
        String address = randomEmail();
        outbox.add(message(address));

        dispatcher.sendDue();
        dispatcher.sendDue();

        assertThat(mailbox.await(address, "Subject")).isNotNull();
        assertThat(attempts(broken)).isPresent();
        outbox.remove(broken);
    }

    @Test
    void givesUpAfterADay() {
        UUID id = outbox.add(message(randomEmail()));
        DATABASE.sql(
                        "UPDATE outgoing_mail SET created_at = now() - interval '25 hours', next_attempt_at = now() + interval '1 hour' WHERE id = :id")
                .param("id", id)
                .update();

        assertThat(dispatcher.removeExpired()).isPositive();
        assertThat(attempts(id)).isEmpty();
    }
}
