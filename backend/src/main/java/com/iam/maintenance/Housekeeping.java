package com.iam.maintenance;

import com.iam.audit.AuditRetention;
import com.iam.identity.AccountService;
import com.iam.membership.DormantMembers;
import com.iam.mfa.TotpService;
import com.iam.notification.MailDispatcher;
import com.iam.oauth.OAuthMaintenance;
import com.iam.session.SessionService;
import java.util.function.IntSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Recurring clean-up. Every task is a single idempotent transaction, so several instances may run them at the same
 * time and an interrupted run is simply finished by the next one.
 */
@Component
class Housekeeping {

    private static final Logger log = LoggerFactory.getLogger(Housekeeping.class);

    private final SessionService sessions;
    private final AccountService accounts;
    private final OAuthMaintenance oauth;
    private final TotpService totp;
    private final MailDispatcher mail;
    private final DormantMembers dormant;
    private final AuditRetention retention;

    Housekeeping(
            SessionService sessions,
            AccountService accounts,
            OAuthMaintenance oauth,
            TotpService totp,
            MailDispatcher mail,
            DormantMembers dormant,
            AuditRetention retention) {
        this.sessions = sessions;
        this.accounts = accounts;
        this.oauth = oauth;
        this.totp = totp;
        this.mail = mail;
        this.dormant = dormant;
        this.retention = retention;
    }

    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT1H")
    void hourly() {
        run("rotate signing keys", oauth::rotateKeys);
        run("encrypt signing keys with the new key", oauth::renewEncryption);
        run("encrypt authenticator seeds with the new key", totp::renewEncryption);
        run("remove expired sessions", sessions::purgeExpired);
        run("remove expired grants", oauth::purgeGrants);
        run("remove expired email links", accounts::purgeTokens);
        run("give up on undeliverable mail", mail::removeExpired);
        run("suspend dormant members", dormant::suspend);
        run("apply audit retention", retention::apply);
    }

    /** One failing task must not keep the others from running. */
    private static void run(String task, IntSupplier work) {
        try {
            int affected = work.getAsInt();
            if (affected > 0) {
                log.info("Housekeeping: {} ({} rows)", task, affected);
            }
        } catch (RuntimeException ex) {
            log.error("Housekeeping failed: {}", task, ex);
        }
    }
}
