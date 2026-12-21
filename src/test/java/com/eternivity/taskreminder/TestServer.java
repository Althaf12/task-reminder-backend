package com.eternivity.taskreminder;

import org.springframework.boot.SpringApplication;

import java.util.Map;

/**
 * The backend on a throwaway database with a known signing secret, for trying the frontend
 * without the shared database. Run with: mvn spring-boot:test-run
 */
public class TestServer {

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(TaskReminderBackendApplication.class);
        app.setDefaultProperties(Map.of(
                "spring.datasource.url", TestDatabase.start(),
                "spring.datasource.username", "root",
                "spring.datasource.password", "",
                "jwt.secret", "test-only-secret-that-is-long-enough-for-hmac-signing!!",
                "app.cors.allowed-origins", "http://localhost:5179",
                "spring.cloud.vault.enabled", "false"));
        app.run(args);
    }
}
