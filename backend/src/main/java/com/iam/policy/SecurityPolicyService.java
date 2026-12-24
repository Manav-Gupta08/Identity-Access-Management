package com.iam.policy;

import com.iam.audit.AuditEvent;
import com.iam.audit.AuditEventType;
import com.iam.audit.AuditService;
import com.iam.common.error.ApiException;
import com.iam.common.security.CurrentAccess;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Service
public class SecurityPolicyService {

    private static final TypeReference<Map<String, Object>> JSON_OBJECT = new TypeReference<>() {};

    private final SecurityPolicyRepository policies;
    private final AuditService audit;
    private final JsonMapper json;

    public SecurityPolicyService(SecurityPolicyRepository policies, AuditService audit, JsonMapper json) {
        this.policies = policies;
        this.audit = audit;
        this.json = json;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void createDefault(UUID organizationId) {
        policies.save(new SecurityPolicy(organizationId));
    }

    @Transactional(readOnly = true)
    public SecurityPolicy get(UUID organizationId) {
        return policies.findById(organizationId).orElseThrow(() -> ApiException.notFound("Security policy"));
    }

    @Transactional(readOnly = true)
    public SecurityPolicySettings settings(UUID organizationId) {
        return get(organizationId).settings();
    }

    @Transactional
    public SecurityPolicySettings update(SecurityPolicySettings requested) {
        if (requested.idleTimeoutMinutes() > requested.sessionLifetimeMinutes()) {
            throw ApiException.invalid("idleTimeoutMinutes", "must not exceed the session lifetime");
        }
        UUID organizationId = CurrentAccess.require().organizationId();
        SecurityPolicy policy = get(organizationId);
        SecurityPolicySettings before = policy.settings();
        if (!Objects.equals(before.version(), requested.version())) {
            throw new ObjectOptimisticLockingFailureException(SecurityPolicy.class, organizationId);
        }
        policy.apply(requested);
        SecurityPolicySettings after = policies.saveAndFlush(policy).settings();
        Map<String, Object> changes = changes(before, after);
        if (!changes.isEmpty()) {
            audit.record(AuditEvent.of(AuditEventType.SECURITY_POLICY_UPDATED)
                    .target("SECURITY_POLICY", organizationId, null)
                    .with("changes", changes));
        }
        return after;
    }

    private Map<String, Object> changes(SecurityPolicySettings before, SecurityPolicySettings after) {
        Map<String, Object> old = json.convertValue(before, JSON_OBJECT);
        Map<String, Object> updated = json.convertValue(after, JSON_OBJECT);
        Map<String, Object> changes = new LinkedHashMap<>();
        updated.forEach((key, value) -> {
            if (!"version".equals(key) && !Objects.equals(old.get(key), value)) {
                Map<String, Object> change = new LinkedHashMap<>();
                change.put("from", old.get(key));
                change.put("to", value);
                changes.put(key, change);
            }
        });
        return changes;
    }
}
