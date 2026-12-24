package com.iam.authorization;

import com.iam.common.security.RequiredAction;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Marks an endpoint any signed-in user may call because it only ever touches their own data. */
@Documented
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface SelfService {

    boolean stepUp() default false;

    /** Pending actions that do not block this endpoint, because calling it is how they get completed. */
    RequiredAction[] allowedDuring() default {};
}
