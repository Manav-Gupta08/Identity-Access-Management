package com.iam.authorization;

import com.iam.common.error.ApiException;
import com.iam.common.error.ErrorCode;
import com.iam.common.security.AccessContext;
import com.iam.common.security.CurrentAccess;
import com.iam.common.security.RequiredAction;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.lang.annotation.Annotation;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Applies the access declaration on each endpoint. An endpoint without one is refused outright, so forgetting to
 * protect a new endpoint makes it unusable rather than open.
 */
@Component
public class AuthorizationInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(AuthorizationInterceptor.class);
    private static final String OWN_PACKAGE = "com.iam.";

    private final AuthorizationService authorization;

    public AuthorizationInterceptor(AuthorizationService authorization) {
        this.authorization = authorization;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method)
                || !method.getBeanType().getName().startsWith(OWN_PACKAGE)) {
            return true;
        }
        RequiresPermission permission = method.getMethodAnnotation(RequiresPermission.class);
        if (permission != null) {
            requireNoPendingActions(CurrentAccess.require());
            authorization.require(permission.value(), pathId(request));
            if (permission.stepUp()) {
                authorization.requireRecentAuthentication();
            }
            return true;
        }
        SelfService selfService = find(method, SelfService.class);
        if (selfService != null) {
            requireNoPendingActions(CurrentAccess.requireUser(), selfService.allowedDuring());
            if (selfService.stepUp()) {
                authorization.requireRecentAuthentication();
            }
            return true;
        }
        if (find(method, PublicEndpoint.class) != null) {
            return true;
        }
        log.error("Endpoint {} declares no access rule and was refused", method.getShortLogMessage());
        throw new ApiException(ErrorCode.ACCESS_DENIED);
    }

    private static void requireNoPendingActions(AccessContext access, RequiredAction... allowed) {
        Set<RequiredAction> pending = access.requiredActions();
        if (!pending.isEmpty() && !overlaps(pending, allowed)) {
            throw new ApiException(ErrorCode.ACTION_REQUIRED).with("requiredActions", pending);
        }
    }

    /** With several actions pending, each is completed through its own endpoint, so one match is enough. */
    private static boolean overlaps(Set<RequiredAction> pending, RequiredAction... allowed) {
        return Arrays.stream(allowed).anyMatch(pending::contains);
    }

    static <A extends Annotation> A find(HandlerMethod method, Class<A> type) {
        A onMethod = method.getMethodAnnotation(type);
        return onMethod != null ? onMethod : AnnotatedElementUtils.findMergedAnnotation(method.getBeanType(), type);
    }

    @SuppressWarnings("unchecked")
    private static String pathId(HttpServletRequest request) {
        Object variables = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        return variables instanceof Map<?, ?> map ? ((Map<String, String>) map).get("id") : null;
    }
}
