package com.iam.notification;

import java.util.List;

/**
 * An email in its parts, before it is rendered.
 *
 * @param actionUrl may contain a single-use token, so this record must never be logged
 */
record MailMessage(
        String to, String subject, List<String> paragraphs, String actionLabel, String actionUrl, String footnote) {

    @Override
    public String toString() {
        return "MailMessage[subject=" + subject + "]";
    }
}
