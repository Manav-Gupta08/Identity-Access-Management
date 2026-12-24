package com.iam.authentication;

import com.iam.common.security.AuthMethod;
import com.iam.session.IssuedSession;
import java.util.Set;

/** Either a finished sign-in or a challenge to answer next. */
public sealed interface LoginOutcome {

    record Completed(IssuedSession session) implements LoginOutcome {}

    /** @param attemptToken identifies the pending attempt; kept in an HttpOnly cookie */
    record ChallengeRequired(String attemptToken, Set<AuthMethod> methods) implements LoginOutcome {
        @Override
        public String toString() {
            return "ChallengeRequired[methods=" + methods + "]";
        }
    }
}
