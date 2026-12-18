package com.scaleurl.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import redis.embedded.RedisServer;

/**
 * Real PostgreSQL and real redis-server processes, started once per test JVM
 * and shared by every integration test context. No Docker required: the
 * binaries ship inside the zonky and embedded-redis test dependencies.
 */
public final class TestInfrastructure {

    private static EmbeddedPostgres postgres;
    private static RedisServer redis;
    private static int redisPort;

    private TestInfrastructure() {
    }

    public static synchronized void start() {
        if (postgres != null) {
            return;
        }
        try {
            postgres = EmbeddedPostgres.builder()
                    .setServerConfig("max_connections", "300")
                    .setServerConfig("fsync", "off")
                    .setServerConfig("synchronous_commit", "off")
                    .start();
            redisPort = freePort();
            redis = RedisServer.newRedisServer()
                    .port(redisPort)
                    .setting("bind 127.0.0.1")
                    .setting("save \"\"")
                    .setting("appendonly no")
                    .build();
            redis.start();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not start embedded test infrastructure", e);
        }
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
        }));
    }

    public static String jdbcUrl() {
        start();
        return postgres.getJdbcUrl("postgres", "postgres");
    }

    public static int redisPort() {
        start();
        return redisPort;
    }

    public static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            socket.setReuseAddress(true);
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
