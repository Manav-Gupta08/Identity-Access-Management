package com.iam.notification;

import java.util.List;

/**
 * An email to send once the current transaction commits.
 *
 * @param actionUrl may contain a single-use token, so this record must never be logged
 */
public record MailMessage(
        String to, String subject, List<String> paragraphs, String actionLabel, String actionUrl, String footnote) {

    @Override
    public String toString() {
        return "MailMessage[subject=" + subject + "]";
    }
}
