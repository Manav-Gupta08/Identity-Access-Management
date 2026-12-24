package com.iam.common.security;

import com.iam.common.tenancy.TenantScope;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;

/** Binds the authenticated organization to the thread so every later transaction is confined to it. */
public class TenantScopeFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        CurrentAccess.find()
                .ifPresent(
                        access -> TenantScope.set(access.organizationId(), access.isUser() ? access.actorId() : null));
        try {
            chain.doFilter(request, response);
        } finally {
            TenantScope.clear();
        }
    }
}
