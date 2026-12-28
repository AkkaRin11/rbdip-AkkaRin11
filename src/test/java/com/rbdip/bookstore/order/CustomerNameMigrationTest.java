package com.rbdip.bookstore.order;

import static org.assertj.core.api.Assertions.assertThat;

import com.rbdip.bookstore.BookstoreApplication;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class CustomerNameMigrationTest {

    private static final int WORKERS = 2;
    private static final int TIMEOUT_SECONDS = 30;

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("customer_migration")
            .withUsername("bookstore")
            .withPassword("bookstore");

    @Test
    void contractMigrationKeepsOrderApiAvailable() throws Exception {
        PGSimpleDataSource dataSource = dataSource();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        flyway(dataSource, "2").migrate();
        seedLegacyData(jdbc);

        flyway(dataSource, "3").migrate();
        jdbc.update("INSERT INTO customers (full_name) VALUES (?)", "New Customer");
        jdbc.update("UPDATE customers SET full_name = ? WHERE full_name = ?", "Changed Name", "Old Customer");
        assertNameParts(jdbc, "New Customer", "New", "Customer");
        assertNameParts(jdbc, "Changed Name", "Changed", "Name");

        flyway(dataSource, "4").migrate();
        assertNameParts(jdbc, "Mononym", "Mononym", "");
        assertNameParts(jdbc, "Trailing ", "Trailing ", "");
        assertNameParts(jdbc, "First  Last", "First", " Last");

        try (var context = new SpringApplicationBuilder(BookstoreApplication.class).run(
                "--server.port=0", "--spring.flyway.enabled=false",
                "--spring.datasource.url=" + postgres.getJdbcUrl(),
                "--spring.datasource.username=" + postgres.getUsername(),
                "--spring.datasource.password=" + postgres.getPassword(),
                "--spring.jpa.properties.hibernate.generate_statistics=false")) {
            int port = ((ServletWebServerApplicationContext) context).getWebServer().getPort();
            TestRestTemplate api = new TestRestTemplate(new RestTemplateBuilder()
                    .rootUri("http://localhost:" + port)
                    .setConnectTimeout(Duration.ofSeconds(TIMEOUT_SECONDS))
                    .setReadTimeout(Duration.ofSeconds(TIMEOUT_SECONDS)));
            verifyApiDuringContract(api, dataSource, jdbc);
        }
    }

    private void seedLegacyData(JdbcTemplate jdbc) {
        jdbc.update("INSERT INTO customers (full_name) VALUES ('Old Customer'), ('Mononym'), ('Trailing '), ('First  Last')");
        jdbc.update("INSERT INTO products (name, price) VALUES ('Migration book', 10)");
        jdbc.update("INSERT INTO orders (customer_id) SELECT id FROM customers WHERE full_name = 'Old Customer'");
    }

    private void assertNameParts(JdbcTemplate jdbc, String fullName, String firstName, String lastName) {
        assertThat(jdbc.queryForMap("SELECT first_name, last_name FROM customers WHERE full_name = ?", fullName))
                .containsEntry("first_name", firstName)
                .containsEntry("last_name", lastName);
    }

    private void verifyApiDuringContract(TestRestTemplate api, PGSimpleDataSource dataSource, JdbcTemplate jdbc)
            throws Exception {
        Long productId = jdbc.queryForObject("SELECT id FROM products", Long.class);
        var request = new CreateOrderRequest("API Customer", "Test Address", null, "regular", null,
                List.of(new CreateOrderRequest.Item(productId, 1)));
        exerciseApi(api, request);
        assertNameParts(jdbc, "API Customer", "API", "Customer");
        migrateUnderLoad(api, request, dataSource);

        assertThat(jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_name = 'customers'",
                String.class)).contains("first_name", "last_name").doesNotContain("full_name");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM customers WHERE first_name = 'API' AND last_name = 'Customer'",
                Integer.class)).isEqualTo(1);
        var response = api.getForEntity("/orders", List.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).anySatisfy(order ->
                assertThat(((Map<?, ?>) order).get("customerFullName")).isEqualTo("Changed Name"));
    }

    private void migrateUnderLoad(TestRestTemplate api, CreateOrderRequest request, PGSimpleDataSource dataSource)
            throws Exception {
        AtomicBoolean contractApplied = new AtomicBoolean();
        AtomicInteger successes = new AtomicInteger();
        CountDownLatch started = new CountDownLatch(WORKERS);
        ExecutorService pool = Executors.newFixedThreadPool(WORKERS);
        List<Future<?>> workers = new ArrayList<>();
        try {
            for (int i = 0; i < WORKERS; i++) {
                workers.add(pool.submit(() -> {
                    exerciseApi(api, request);
                    successes.incrementAndGet();
                    started.countDown();
                    while (!contractApplied.get() && !Thread.currentThread().isInterrupted()) {
                        exerciseApi(api, request);
                        successes.incrementAndGet();
                    }
                    exerciseApi(api, request);
                    successes.incrementAndGet();
                }));
            }
            assertThat(started.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
            int beforeContract = successes.get();
            flyway(dataSource, "5").migrate();
            contractApplied.set(true);
            for (Future<?> worker : workers) {
                worker.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            }
            assertThat(successes.get()).isGreaterThanOrEqualTo(beforeContract + WORKERS);
        } finally {
            contractApplied.set(true);
            pool.shutdownNow();
            assertThat(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
        }
    }

    private void exerciseApi(TestRestTemplate api, CreateOrderRequest request) {
        assertThat(api.postForEntity("/orders", request, Map.class).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        var response = api.getForEntity("/orders", List.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotEmpty();
    }

    private PGSimpleDataSource dataSource() {
        PGSimpleDataSource dataSource = new PGSimpleDataSource();
        dataSource.setUrl(postgres.getJdbcUrl());
        dataSource.setUser(postgres.getUsername());
        dataSource.setPassword(postgres.getPassword());
        return dataSource;
    }

    private Flyway flyway(PGSimpleDataSource dataSource, String target) {
        return Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").target(target).load();
    }
}
