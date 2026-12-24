package com.iam.common.security;

import java.io.Serial;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;

/** Carries an {@link AccessContext} through Spring Security. Its name is the actor's immutable ID. */
public final class AccessAuthentication extends AbstractAuthenticationToken {

    @Serial
    private static final long serialVersionUID = 1L;

    private final transient AccessContext context;

    public AccessAuthentication(AccessContext context) {
        super(AuthorityUtils.createAuthorityList(context.permissions()));
        this.context = context;
        setAuthenticated(true);
    }

    @Override
    public AccessContext getPrincipal() {
        return context;
    }

    @Override
    public Object getCredentials() {
        return null;
    }

    @Override
    public String getName() {
        return context.actorId().toString();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof AccessAuthentication that && context.equals(that.context);
    }

    @Override
    public int hashCode() {
        return context.hashCode();
    }
}
