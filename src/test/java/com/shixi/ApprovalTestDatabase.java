package com.shixi;

import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ApprovalTestDatabase {
    private static final Pattern DATABASE = Pattern.compile("(?i)jdbc:mysql:(?://)?[^/]*/([^?;]+)");
    private static final Object LOCK = new Object();
    private static DriverManagerDataSource dataSource;
    private static RuntimeException failure;

    private ApprovalTestDatabase() {}

    public static DriverManagerDataSource dataSource() {
        synchronized (LOCK) {
            if (failure != null) throw failure;
            if (dataSource == null) {
                try {
                    dataSource = open();
                } catch (RuntimeException e) {
                    failure = e;
                    throw e;
                }
            }
            return dataSource;
        }
    }

    public static String databaseName(String jdbcUrl) {
        if (jdbcUrl == null) return "";
        Matcher matcher = DATABASE.matcher(jdbcUrl.trim());
        return matcher.find() ? matcher.group(1) : "";
    }

    public static void rejectApplicationDatabase(String jdbcUrl) {
        String name = databaseName(jdbcUrl);
        if (name.isBlank()) {
            throw new IllegalStateException("APPROVAL_TEST_JDBC must name an isolated empty database.");
        }
        if ("enterprise_ai_agent".equals(name.toLowerCase(Locale.ROOT))) {
            throw new IllegalStateException(
                    "Refusing to run tests against the application or demo database enterprise_ai_agent.");
        }
    }

    private static DriverManagerDataSource open() {
        String jdbc = trimToNull(System.getenv("APPROVAL_TEST_JDBC"));
        if (jdbc != null) {
            rejectApplicationDatabase(jdbc);
            return new DriverManagerDataSource(jdbc,
                    System.getenv("APPROVAL_TEST_USER"),
                    System.getenv("APPROVAL_TEST_PASSWORD"));
        }
        if (!dockerAvailable()) {
            throw new IllegalStateException(
                    "MySQL tests require Docker or APPROVAL_TEST_JDBC pointing at an isolated empty approval_test database. "
                            + "They never use the application or demo database.");
        }
        MySQLContainer<?> mysql = new MySQLContainer<>(DockerImageName.parse("mysql:8.4"))
                .withDatabaseName("approval_test")
                .withUsername("approval")
                .withPassword("approval-test-only")
                .withUrlParam("allowPublicKeyRetrieval", "true")
                .withUrlParam("useSSL", "false");
        mysql.start();
        Runtime.getRuntime().addShutdownHook(new Thread(mysql::stop));
        return new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
    }

    private static boolean dockerAvailable() {
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
