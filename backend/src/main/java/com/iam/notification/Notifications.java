package com.iam.notification;

import com.iam.common.config.IamProperties;
import com.iam.common.web.RequestMetadata;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Composes every email the platform sends. Tokens travel in the URL fragment, which browsers do not send to servers,
 * keeping them out of access logs and referrer headers.
 */
@Component
public class Notifications {

    private final Outbox outbox;
    private final ApplicationEventPublisher events;
    private final String baseUrl;

    Notifications(Outbox outbox, ApplicationEventPublisher events, IamProperties properties) {
        this.outbox = outbox;
        this.events = events;
        this.baseUrl = properties.publicUrl().toString();
    }

    public void verifyEmail(String to, String name, String token) {
        send(
                to,
                "Verify your email address",
                List.of(
                        "Hi " + name + ",",
                        "Confirm that this address belongs to you to finish creating your account."),
                "Verify email",
                "/verify-email#token=" + token,
                "The link works once and expires in 24 hours. If you did not sign up, ignore this email.");
    }

    public void accountExists(String to, String name) {
        send(
                to,
                "You already have an account",
                List.of(
                        "Hi " + name + ",",
                        "Someone tried to use this address for another account, but it already has one. If that was you,"
                                + " sign in, or reset your password if you no longer remember it."),
                "Sign in",
                "/login",
                "If it was not you, no action is needed. Nothing about your account has changed.");
    }

    public void confirmNewEmail(String to, String name, String token) {
        send(
                to,
                "Confirm your new email address",
                List.of("Hi " + name + ",", "Confirm that this address belongs to you to sign in with it from now on."),
                "Use this address",
                "/verify-email#token=" + token + "&change=1",
                "The link works once and expires in 24 hours. If you did not ask for this, ignore this email.");
    }

    public void emailChanged(String previousAddress, String name) {
        send(
                previousAddress,
                "Your email address was changed",
                List.of(
                        "Hi " + name + ",",
                        "Your account now uses another email address. This one no longer works for signing in."),
                "Go to sign in",
                "/login",
                "If this was not you, contact your administrator right away.");
    }

    public void activateAccount(String to, String name, String organization, String token) {
        send(
                to,
                "Activate your " + organization + " account",
                List.of(
                        "Hi " + name + ",",
                        organization + " created an account for you. Choose a password to activate it."),
                "Activate account",
                "/reset-password#token=" + token + "&activate=1",
                "The link works once and expires in 72 hours.");
    }

    public void invitation(String to, String organization, String inviter, String token) {
        send(
                to,
                inviter + " invited you to " + organization,
                List.of("Hi,", inviter + " invited you to join " + organization + "."),
                "Accept invitation",
                "/invitation#token=" + token,
                "If you were not expecting this, ignore this email.");
    }

    public void resetPassword(String to, String name, String token) {
        send(
                to,
                "Reset your password",
                List.of("Hi " + name + ",", "We received a request to reset your password."),
                "Choose a new password",
                "/reset-password#token=" + token,
                "The link works once and expires in 30 minutes. If you did not ask for this, your password is unchanged.");
    }

    public void passwordChanged(String to, String name) {
        send(
                to,
                "Your password was changed",
                List.of(
                        "Hi " + name + ",",
                        "The password for your account was just changed and your other sessions were signed out."),
                "Review account security",
                "/account/security",
                "If this was not you, reset your password now and contact your administrator.");
    }

    public void accountLocked(String to, String name, int minutes) {
        send(
                to,
                "Your account is temporarily locked",
                List.of(
                        "Hi " + name + ",",
                        "There were too many failed sign-in attempts on your account. It unlocks automatically in "
                                + minutes + " minutes."),
                "Reset password",
                "/forgot-password",
                "If you did not make these attempts, someone may be guessing your password. Consider changing it.");
    }

    public void factorChanged(String to, String name, String change) {
        send(
                to,
                "Your sign-in methods changed",
                List.of("Hi " + name + ",", change),
                "Review account security",
                "/account/security",
                "If this was not you, reset your password now and contact your administrator.");
    }

    public void newSignIn(String to, String name) {
        RequestMetadata request = RequestMetadata.current();
        send(
                to,
                "New sign-in to your account",
                List.of(
                        "Hi " + name + ",",
                        "Your account was used to sign in from an address we have not seen before: "
                                + request.ipAddress() + "."),
                "Review sessions",
                "/account/sessions",
                "If this was you, no action is needed.");
    }

    private void send(String to, String subject, List<String> paragraphs, String label, String path, String footnote) {
        MailMessage message = new MailMessage(to, subject, paragraphs, label, baseUrl + path, footnote);
        events.publishEvent(new MailDispatcher.Added(outbox.add(message)));
    }
}
