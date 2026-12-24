package com.iam.support;

import com.iam.support.Browser.Response;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Runs the whole application against real PostgreSQL and Redis, reached over HTTP. All classes share one instance.
 * Every test creates its own organization with random names, so classes can run in parallel.
 */
@SpringBootTest(
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = {"management.server.port=0", "logging.structured.format.console="})
@Import(IntegrationTest.MailConfiguration.class)
public abstract class IntegrationTest {

    protected static final String PASSWORD = "correct-horse-battery-staple";
    protected static final String ISSUER = "https://id.example.test";

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine")
            .withDatabaseName("iam")
            .withEnv("IAM_DB_OWNER_PASSWORD", "owner")
            .withEnv("IAM_DB_APP_PASSWORD", "app")
            .withCopyFileToContainer(
                    MountableFile.forHostPath("../infrastructure/postgres/init-roles.sh", 0755),
                    "/docker-entrypoint-initdb.d/10-roles.sh")
            .withCommand("postgres", "-c", "fsync=off", "-c", "full_page_writes=off", "-c", "synchronous_commit=off");

    private static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    static {
        Startables.deepStart(POSTGRES, REDIS).join();
    }

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.password", () -> "app");
        registry.add("spring.flyway.password", () -> "owner");
        registry.add("spring.data.redis.url", () -> "redis://" + REDIS.getHost() + ":" + REDIS.getFirstMappedPort());
        registry.add("iam.public-url", () -> ISSUER);
        registry.add("iam.crypto.encryption-key", IntegrationTest::randomKey);
        registry.add("iam.crypto.hmac-key", IntegrationTest::randomKey);
    }

    private static String randomKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }

    @TestConfiguration
    static class MailConfiguration {

        @Bean
        @Primary
        TestMailbox testMailbox() {
            return new TestMailbox();
        }
    }

    @LocalServerPort
    private int port;

    @Autowired
    protected TestMailbox mailbox;

    /** Connects as superuser, which row-level security does not apply to. For arranging and checking state only. */
    protected static final JdbcClient DATABASE = JdbcClient.create(
            new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));

    /** Connects exactly as the application does at runtime. */
    protected static DriverManagerDataSource runtimeDataSource() {
        return new DriverManagerDataSource(POSTGRES.getJdbcUrl(), "iam_app", "app");
    }

    /** An organization with its signed-in owner. */
    protected record Tenant(UUID id, String slug, Person owner) {}

    protected record Person(UUID id, String email, Browser browser) {}

    protected Browser browser() {
        return new Browser("http://localhost:" + port);
    }

    protected static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 13);
    }

    protected static String randomEmail() {
        return unique("person") + "@example.test";
    }

    /** Goes through real registration, email verification and sign-in. */
    protected Tenant newTenant() {
        String slug = unique("org");
        String email = randomEmail();
        Browser browser = browser();
        browser.post(
                        "/api/v1/auth/register",
                        Map.of(
                                "email", email,
                                "displayName", "Olivia Owner",
                                "password", PASSWORD,
                                "organizationName", "Organization " + slug,
                                "organizationSlug", slug))
                .expect(202);
        browser.post(
                        "/api/v1/auth/email/verify",
                        Map.of("token", mailbox.await(email, "Verify").token()))
                .expect(204);
        signIn(browser, email);
        Response session = browser.get("/api/v1/auth/session").expect(200);
        return new Tenant(
                UUID.fromString(session.json().at("/organization/id").asString()),
                slug,
                new Person(UUID.fromString(session.json().at("/user/id").asString()), email, browser));
    }

    protected static Response signIn(Browser browser, String email) {
        return browser.post("/api/v1/auth/login", Map.of("email", email, "password", PASSWORD))
                .expect(200);
    }

    /** Adds a signed-in member holding the given organization roles. */
    protected Person newMember(Tenant tenant, String... roleKeys) {
        List<UUID> roleIds = java.util.Arrays.stream(roleKeys)
                .map(key -> roleId(tenant, key))
                .toList();
        String email = randomEmail();
        UUID id = UUID.fromString(tenant.owner()
                .browser()
                .post("/api/v1/users", Map.of("email", email, "displayName", "Max Member", "roleIds", roleIds))
                .expect(201)
                .text("id"));
        Browser browser = browser();
        browser.post(
                        "/api/v1/auth/password/reset",
                        Map.of("token", mailbox.await(email, "Activate").token(), "password", PASSWORD))
                .expect(204);
        signIn(browser, email);
        return new Person(id, email, browser);
    }

    protected static UUID roleId(Tenant tenant, String key) {
        return DATABASE.sql(
                        "SELECT id FROM roles WHERE key = :key AND application_id IS NULL AND (organization_id IS NULL OR organization_id = :org)")
                .param("key", key)
                .param("org", tenant.id())
                .query(UUID.class)
                .single();
    }

    /** Changes some settings of the security policy and keeps the rest. */
    protected static void updatePolicy(Tenant tenant, Map<String, Object> changes) {
        Browser owner = tenant.owner().browser();
        ObjectNode policy =
                (ObjectNode) owner.get("/api/v1/security-policy").expect(200).json();
        changes.forEach((name, value) -> policy.set(name, JsonMapper.shared().valueToTree(value)));
        owner.put("/api/v1/security-policy", policy).expect(200);
    }

    /** Makes the last proof of identity too old for sensitive operations. */
    protected static void ageAuthentication(Person person) {
        DATABASE.sql(
                        "UPDATE user_sessions SET reauthenticated_at = reauthenticated_at - interval '1 day' WHERE user_id = :id")
                .param("id", person.id())
                .update();
    }
}
