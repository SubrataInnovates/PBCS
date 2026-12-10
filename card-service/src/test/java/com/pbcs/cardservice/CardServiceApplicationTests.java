
package com.pbcs.cardservice;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@Testcontainers
@ActiveProfiles("test")
class CardServiceApplicationTests {

    @Container
    static final MySQLContainer mysql =
            new MySQLContainer("mysql:8.4")
                    .withDatabaseName("pbcs_test_db")
                    .withUsername("test")
                    .withPassword("test");


    @DynamicPropertySource
    static void configureProperties(
            DynamicPropertyRegistry registry) {

        // Datasource configuration

        registry.add(
                "spring.datasource.url",
                mysql::getJdbcUrl
        );

        registry.add(
                "spring.datasource.username",
                mysql::getUsername
        );

        registry.add(
                "spring.datasource.password",
                mysql::getPassword
        );

        // Flyway configuration

        registry.add(
                "spring.flyway.url",
                mysql::getJdbcUrl
        );

        registry.add(
                "spring.flyway.user",
                mysql::getUsername
        );

        registry.add(
                "spring.flyway.password",
                mysql::getPassword
        );
    }


    @Test
    void contextLoads() {

        // Verifies that the entire Spring
        // ApplicationContext starts successfully.
    }
}
