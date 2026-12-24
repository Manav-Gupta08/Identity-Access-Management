package com.iam.oauth;

import com.iam.common.error.ApiException;
import com.iam.common.error.ProblemWriter;
import com.iam.common.web.RateLimiter;
import com.iam.common.web.RequestMetadata;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpMethod;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Caps back-channel requests per source address. The limit is not tied to the client ID, which is public: anyone
 * could otherwise use it up on a client's behalf.
 */
class TokenRequestLimiter extends OncePerRequestFilter {

    private final RateLimiter limiter;
    private final ProblemWriter problems;
    private final int perMinute;

    TokenRequestLimiter(RateLimiter limiter, ProblemWriter problems, int perMinute) {
        this.limiter = limiter;
        this.problems = problems;
        this.perMinute = perMinute;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !HttpMethod.POST.matches(request.getMethod())
                || AuthorizationRequestFilter.ENDPOINT.equals(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long retryAfter =
                limiter.tryAcquire("oauth-ip", RequestMetadata.current().ipAddress(), perMinute);
        if (retryAfter > 0) {
            problems.write(response, ApiException.rateLimited(retryAfter));
            return;
        }
        chain.doFilter(request, response);
    }
}
