package com.iam.policy;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface SecurityPolicyRepository extends JpaRepository<SecurityPolicy, UUID> {}
