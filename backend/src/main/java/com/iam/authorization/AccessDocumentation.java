package com.iam.authorization;

import io.swagger.v3.oas.models.Operation;
import org.springdoc.core.customizers.GlobalOperationCustomizer;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;

/** Adds to the OpenAPI document what each operation demands, read from the annotations that enforce it. */
@Component
class AccessDocumentation implements GlobalOperationCustomizer {

    private static final String ACCESS = "x-access";
    private static final String STEP_UP = "x-step-up";

    @Override
    public Operation customize(Operation operation, HandlerMethod method) {
        RequiresPermission permission = method.getMethodAnnotation(RequiresPermission.class);
        SelfService selfService = AuthorizationInterceptor.find(method, SelfService.class);
        if (permission != null) {
            describe(operation, permission.value(), permission.stepUp());
        } else if (selfService != null) {
            describe(operation, "self", selfService.stepUp());
        } else if (AuthorizationInterceptor.find(method, PublicEndpoint.class) != null) {
            describe(operation, "public", false);
        }
        return operation;
    }

    private static void describe(Operation operation, String access, boolean stepUp) {
        operation.addExtension(ACCESS, access);
        operation.addExtension(STEP_UP, stepUp);
    }
}
