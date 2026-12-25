package com.iam.support;

import jakarta.mail.BodyPart;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.awaitility.Awaitility;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/** Keeps outgoing mail in memory. Addresses are random per test, so parallel tests never see each other's mail. */
public class TestMailbox extends JavaMailSenderImpl {

    private static final Pattern TOKEN = Pattern.compile("#token=([A-Za-z0-9_-]+)");

    private final List<Mail> mails = new CopyOnWriteArrayList<>();
    private final Set<String> refused = ConcurrentHashMap.newKeySet();

    public record Mail(String to, String subject, String text) {

        /** The one-time token inside the link. */
        public String token() {
            Matcher matcher = TOKEN.matcher(text);
            if (!matcher.find()) {
                throw new AssertionError("No token in mail: " + subject);
            }
            return matcher.group(1);
        }
    }

    @Override
    public MimeMessage createMimeMessage() {
        return new MimeMessage(Session.getInstance(new Properties()));
    }

    @Override
    protected void doSend(MimeMessage[] messages, Object[] originals) {
        for (MimeMessage message : messages) {
            try {
                message.saveChanges();
                String to = message.getAllRecipients()[0].toString();
                if (refused.contains(to)) {
                    throw new MailSendException("The mail server is unavailable");
                }
                mails.add(new Mail(to, message.getSubject(), plainText(message.getContent())));
            } catch (MessagingException | IOException ex) {
                throw new IllegalStateException(ex);
            }
        }
    }

    private static String plainText(Object content) throws MessagingException, IOException {
        if (content instanceof Multipart parts) {
            for (int i = 0; i < parts.getCount(); i++) {
                BodyPart part = parts.getBodyPart(i);
                String text = part.isMimeType("text/html") ? null : plainText(part.getContent());
                if (text != null) {
                    return text;
                }
            }
            return null;
        }
        return content.toString();
    }

    /** Behaves like a mail server that is down, for mail to this address. */
    public void refuse(String address) {
        refused.add(address);
    }

    public void accept(String address) {
        refused.remove(address);
    }

    /** Waits for the newest mail whose subject contains the given text. */
    public Mail await(String to, String subject) {
        return Awaitility.await()
                .atMost(Duration.ofSeconds(10))
                .pollInterval(Duration.ofMillis(10))
                .until(() -> find(to, subject), mail -> mail != null);
    }

    private Mail find(String to, String subject) {
        return mails.stream()
                .filter(mail -> mail.to().equals(to) && mail.subject().contains(subject))
                .reduce((first, second) -> second)
                .orElse(null);
    }

    public List<Mail> sentTo(String address) {
        return mails.stream().filter(mail -> mail.to().equals(address)).toList();
    }
}
