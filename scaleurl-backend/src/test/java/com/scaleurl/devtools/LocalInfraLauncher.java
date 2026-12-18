package com.scaleurl.devtools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.CountDownLatch;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import redis.embedded.RedisServer;

/**
 * Starts a real PostgreSQL 14 and a real redis-server on the standard ports so the
 * application can run locally with nothing installed and no Docker. Development aid only:
 * it lives in test scope and is never packaged with the application.
 *
 * <pre>
 *   ./mvnw test-compile exec:java -Dexec.classpathScope=test \
 *       -Dexec.mainClass=com.scaleurl.devtools.LocalInfraLauncher
 * </pre>
 *
 * Data is kept in {@code .local-infra/pgdata} between runs. PostgreSQL uses trust
 * authentication on 127.0.0.1, which is why the app's default empty DB_PASSWORD works.
 * Ports can be changed with the PG_PORT and REDIS_PORT environment variables.
 */
public final class LocalInfraLauncher {

    private LocalInfraLauncher() {
    }

    public static void main(String[] args) throws Exception {
        int pgPort = Integer.parseInt(env("PG_PORT", "5432"));
        int redisPort = Integer.parseInt(env("REDIS_PORT", "6379"));
        Path dataDir = Path.of(env("LOCAL_INFRA_DIR", ".local-infra")).toAbsolutePath().resolve("pgdata");
        Files.createDirectories(dataDir.getParent());

        EmbeddedPostgres postgres = EmbeddedPostgres.builder()
                .setPort(pgPort)
                .setDataDirectory(dataDir)
                .setCleanDataDirectory(false)
                .setServerConfig("max_connections", "200")
                .setServerConfig("listen_addresses", "127.0.0.1")
                .start();
        ensureDatabase(pgPort);

        RedisServer redis = RedisServer.newRedisServer()
                .port(redisPort)
                .setting("bind 127.0.0.1")
                .setting("save \"\"")
                .setting("appendonly no")
                .setting("maxmemory 256mb")
                .setting("maxmemory-policy allkeys-lru")
                .build();
        redis.start();

        CountDownLatch stop = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                redis.stop();
            } catch (IOException ignored) {
                // best effort
            }
            try {
                postgres.close();
            } catch (IOException ignored) {
                // best effort
            }
            stop.countDown();
        }, "local-infra-shutdown"));

        System.out.printf("""

                Local infrastructure is running (Ctrl+C to stop)
                  PostgreSQL : jdbc:postgresql://localhost:%d/scaleurl   user: scaleurl  (no password)
                  Redis      : localhost:%d
                  Data dir   : %s

                """, pgPort, redisPort, dataDir);
        stop.await();
    }

    /** Creates the scaleurl role and database on first start. */
    private static void ensureDatabase(int port) throws SQLException {
        String url = "jdbc:postgresql://127.0.0.1:" + port + "/postgres";
        try (Connection c = DriverManager.getConnection(url, "postgres", "");
             Statement s = c.createStatement()) {
            try (ResultSet rs = s.executeQuery("SELECT 1 FROM pg_roles WHERE rolname = 'scaleurl'")) {
                if (!rs.next()) {
                    s.execute("CREATE ROLE scaleurl LOGIN");
                }
            }
            try (ResultSet rs = s.executeQuery("SELECT 1 FROM pg_database WHERE datname = 'scaleurl'")) {
                if (!rs.next()) {
                    s.execute("CREATE DATABASE scaleurl OWNER scaleurl");
                }
            }
        }
    }

    private static String env(String name, String fallback) {
        String v = System.getenv(name);
        return v == null || v.isBlank() ? fallback : v;
    }
}
