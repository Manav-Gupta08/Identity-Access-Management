package com.iam.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.springframework.util.FileSystemUtils;

/**
 * A real PostgreSQL and Redis for the length of one test run, started by the script that also serves development. Row
 * level security, triggers and expiry are part of what is being tested, so nothing here is imitated.
 */
final class LocalServices {

    static final String SUPERUSER = "postgres";
    static final String SUPERUSER_PASSWORD = "superuser";
    static final String OWNER_PASSWORD = "owner";
    static final String APP_PASSWORD = "app";

    private static final String REDIS_PASSWORD = "redis";
    private static final Path SCRIPT = Path.of("../scripts/services.sh").toAbsolutePath();
    private static final long TIMEOUT_SECONDS = 60;

    private final Path directory;
    private final int databasePort;
    private final int redisPort;

    private LocalServices(Path directory, int databasePort, int redisPort) {
        this.directory = directory;
        this.databasePort = databasePort;
        this.redisPort = redisPort;
    }

    static LocalServices start() {
        try {
            LocalServices services =
                    new LocalServices(Files.createTempDirectory("iam-services"), freePort(), freePort());
            Runtime.getRuntime().addShutdownHook(new Thread(services::stop));
            services.run("start", "postgres", "redis");
            return services;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    String databaseUrl() {
        return "jdbc:postgresql://127.0.0.1:" + databasePort + "/iam";
    }

    String redisUrl() {
        return "redis://:" + REDIS_PASSWORD + "@127.0.0.1:" + redisPort;
    }

    private void stop() {
        try {
            run("stop");
            FileSystemUtils.deleteRecursively(directory);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private void run(String action, String... services) throws IOException {
        ProcessBuilder command = new ProcessBuilder(SCRIPT.toString(), action, directory.toString());
        command.command().addAll(List.of(services));
        command.environment()
                .putAll(Map.of(
                        "IAM_DB_PORT", String.valueOf(databasePort),
                        "IAM_REDIS_PORT", String.valueOf(redisPort),
                        "IAM_DB_SUPERUSER_PASSWORD", SUPERUSER_PASSWORD,
                        "IAM_DB_OWNER_PASSWORD", OWNER_PASSWORD,
                        "IAM_DB_APP_PASSWORD", APP_PASSWORD,
                        "IAM_REDIS_PASSWORD", REDIS_PASSWORD,
                        "THROWAWAY", "1"));
        // The services outlive the script, so its output must not go to a pipe they would keep open.
        command.redirectErrorStream(true)
                .redirectOutput(directory.resolve("script.log").toFile());
        Process process = command.start();
        try {
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS) || process.exitValue() != 0) {
                process.destroyForcibly();
                throw new IllegalStateException("Could not " + action + " PostgreSQL and Redis: "
                        + Files.readString(directory.resolve("script.log")));
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }
}
