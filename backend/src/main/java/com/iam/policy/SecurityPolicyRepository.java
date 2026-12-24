package com.iam.policy;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

@Transactional(readOnly = true)
interface SecurityPolicyRepository extends JpaRepository<SecurityPolicy, UUID> {}
