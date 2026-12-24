package com.iam.authentication;

import com.iam.common.tenancy.SystemTransactional;
import org.springframework.stereotype.Component;

/** Groups several steps of registration into one system-scoped transaction. */
@Component
class SystemUnitOfWork {

    @SystemTransactional
    public void run(Runnable work) {
        work.run();
    }
}
