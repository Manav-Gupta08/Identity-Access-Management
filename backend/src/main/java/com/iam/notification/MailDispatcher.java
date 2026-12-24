package com.iam.notification;

import com.iam.common.config.IamProperties;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.util.HtmlUtils;

/**
 * Delivers mail after the transaction that asked for it commits, away from the request thread. Response times
 * therefore do not reveal whether an address has an account.
 */
@Component
class MailDispatcher {

    private static final Logger log = LoggerFactory.getLogger(MailDispatcher.class);
    private static final int ATTEMPTS = 3;
    private static final Duration BACKOFF = Duration.ofSeconds(2);

    private final JavaMailSender sender;
    private final String from;

    MailDispatcher(JavaMailSender sender, IamProperties properties) {
        this.sender = sender;
        this.from = properties.mail().from();
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    void dispatch(MailMessage message) throws InterruptedException {
        for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
            try {
                sender.send(render(message));
                return;
            } catch (MailException | MessagingException ex) {
                if (attempt == ATTEMPTS) {
                    log.error("Giving up on mail '{}' after {} attempts", message.subject(), ATTEMPTS, ex);
                } else {
                    Thread.sleep(BACKOFF.multipliedBy(attempt));
                }
            }
        }
    }

    private MimeMessage render(MailMessage message) throws MessagingException {
        MimeMessage mime = sender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(mime, true, StandardCharsets.UTF_8.name());
        helper.setFrom(from);
        helper.setTo(message.to());
        helper.setSubject(message.subject());
        helper.setText(plain(message), html(message));
        return mime;
    }

    private static String plain(MailMessage message) {
        return String.join("\n\n", message.paragraphs())
                + "\n\n" + message.actionLabel() + ": " + message.actionUrl()
                + "\n\n" + message.footnote() + "\n";
    }

    private static String html(MailMessage message) {
        String body = message.paragraphs().stream()
                .map(text -> "<p style=\"margin:0 0 16px\">" + HtmlUtils.htmlEscape(text) + "</p>")
                .collect(Collectors.joining());
        return """
                <!doctype html>
                <html lang="en"><body style="margin:0;padding:32px 16px;background:#f1f5f9;\
                font:15px/1.6 -apple-system,'Segoe UI',Roboto,sans-serif;color:#0f172a">
                <div style="max-width:520px;margin:auto;background:#fff;border:1px solid #e2e8f0;border-radius:12px;padding:32px">
                <p style="margin:0 0 24px;font-weight:700;letter-spacing:.02em;color:#4f46e5">Identity and Access Management</p>
                %s
                <p style="margin:24px 0"><a href="%s" style="display:inline-block;background:#4f46e5;color:#fff;\
                text-decoration:none;padding:11px 20px;border-radius:8px;font-weight:600">%s</a></p>
                <p style="margin:0;font-size:13px;color:#64748b">%s</p>
                </div></body></html>
                """.formatted(
                        body,
                        HtmlUtils.htmlEscape(message.actionUrl()),
                        HtmlUtils.htmlEscape(message.actionLabel()),
                        HtmlUtils.htmlEscape(message.footnote()));
    }
}
