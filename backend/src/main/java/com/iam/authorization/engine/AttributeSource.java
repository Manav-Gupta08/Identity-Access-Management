package com.iam.authorization.engine;

import com.iam.common.security.AccessContext;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** The facts a policy can refer to, under stable dotted names. */
public final class AttributeSource {

    public static final String APPLICATION_ACCESS = "application.access";
    private static final String CUSTOM_PREFIX = "user.attributes.";

    /** Attributes offered in the policy editor, in display order. */
    public static final List<String> NAMES = List.of(
            "user.id",
            "user.email",
            "user.email_domain",
            "user.job_title",
            "user.department",
            "user.roles",
            "resource.type",
            "resource.id",
            "resource.name",
            "resource.application_type",
            "resource.application_roles",
            "action",
            "organization.id",
            "organization.slug",
            "environment.ip",
            "environment.time",
            "environment.day_of_week",
            "environment.assurance_level",
            "environment.auth_methods");

    private static final Set<String> KNOWN = Set.copyOf(NAMES);

    private final Map<String, Object> values;
    private final Map<String, Object> custom;

    private AttributeSource(Map<String, Object> values, Map<String, Object> custom) {
        this.values = values;
        this.custom = custom == null ? Map.of() : custom;
    }

    static boolean isKnown(String name) {
        return KNOWN.contains(name) || name.startsWith(CUSTOM_PREFIX) && name.length() > CUSTOM_PREFIX.length();
    }

    public static AttributeSource forManagement(
            AccessContext access, String action, String resourceId, String ip, Instant now) {
        Map<String, Object> values = new HashMap<>();
        values.put("user.id", access.actorId());
        values.put("user.email", access.actorLabel());
        values.put("user.email_domain", domainOf(access.actorLabel()));
        values.put("user.job_title", access.jobTitle());
        values.put("user.department", access.department());
        values.put("user.roles", access.roles());
        values.put("resource.type", action.substring(0, action.indexOf('.')));
        values.put("resource.id", resourceId);
        values.put("organization.id", access.organizationId());
        values.put("organization.slug", access.organizationSlug());
        environment(values, action, ip, now, access.assuranceLevel(), names(access.authMethods()));
        return new AttributeSource(values, access.attributes());
    }

    public static AttributeSource forApplication(ApplicationAccessRequest request) {
        Map<String, Object> values = new HashMap<>();
        values.put("user.id", request.userId());
        values.put("user.email", request.email());
        values.put("user.email_domain", domainOf(request.email()));
        values.put("user.job_title", request.jobTitle());
        values.put("user.department", request.department());
        values.put("user.roles", request.organizationRoles());
        values.put("resource.type", "application");
        values.put("resource.id", request.applicationId());
        values.put("resource.name", request.applicationName());
        values.put("resource.application_type", request.applicationType());
        values.put("resource.application_roles", request.applicationRoles());
        values.put("organization.id", request.organizationId());
        values.put("organization.slug", request.organizationSlug());
        environment(
                values,
                APPLICATION_ACCESS,
                request.ipAddress(),
                request.at(),
                request.assuranceLevel(),
                request.authMethods());
        return new AttributeSource(values, request.attributes());
    }

    private static void environment(
            Map<String, Object> values, String action, String ip, Instant now, int assurance, Set<String> methods) {
        ZonedDateTime utc = now.atZone(ZoneOffset.UTC);
        values.put("action", action);
        values.put("environment.ip", ip);
        values.put("environment.time", utc.toLocalTime().truncatedTo(ChronoUnit.MINUTES));
        values.put("environment.day_of_week", utc.getDayOfWeek());
        values.put("environment.assurance_level", assurance);
        values.put("environment.auth_methods", methods);
    }

    private static Set<String> names(Set<? extends Enum<?>> values) {
        Set<String> names = new TreeSet<>();
        values.forEach(value -> names.add(value.name()));
        return names;
    }

    private static String domainOf(String email) {
        int at = email == null ? -1 : email.lastIndexOf('@');
        return at < 0 ? null : email.substring(at + 1);
    }

    Object get(String name) {
        return name.startsWith(CUSTOM_PREFIX) ? custom.get(name.substring(CUSTOM_PREFIX.length())) : values.get(name);
    }

    String action() {
        return (String) values.get("action");
    }

    String applicationId() {
        return "application".equals(values.get("resource.type")) && values.get("resource.id") != null
                ? values.get("resource.id").toString()
                : null;
    }
}
