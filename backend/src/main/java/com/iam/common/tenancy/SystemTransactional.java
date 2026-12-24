package com.iam.common.tenancy;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.core.annotation.AliasFor;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Opens a transaction that can see every tenant. Reserved for work that happens before a tenant is known, such as
 * signing in or resolving a token, and for maintenance jobs. An architecture test limits which packages may use it.
 *
 * <p>Joining an existing tenant transaction does not widen it: the scope is fixed when a transaction begins.
 */
@Documented
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Transactional(label = SystemTransactional.LABEL)
public @interface SystemTransactional {

    String LABEL = "system-scope";

    @AliasFor(annotation = Transactional.class)
    Propagation propagation() default Propagation.REQUIRED;

    @AliasFor(annotation = Transactional.class)
    boolean readOnly() default false;

    @AliasFor(annotation = Transactional.class)
    Class<? extends Throwable>[] noRollbackFor() default {};
}
