package com.eternivity.taskreminder;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

// Users come from the shared sign-in cookie, so Spring must not make up a default one.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@EnableJpaRepositories(basePackages = "com.eternivity.taskreminder.repository")
@EnableScheduling
public class TaskReminderBackendApplication {

	public static void main(String[] args) {
		SpringApplication.run(TaskReminderBackendApplication.class, args);
	}

}