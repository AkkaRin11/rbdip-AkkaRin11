package com.rbdip.bookstore.order;

import static org.assertj.core.api.Assertions.assertThat;

import com.rbdip.bookstore.reference.AbstractIntegrationTest;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class OrderNormalizationTest extends AbstractIntegrationTest {

    @Test
    void repeatedOrdersReferenceTheSameCustomerAndProduct() {
        var productResponse = restTemplate.postForEntity("/products", Map.of("name", "Book", "price", "20"), Map.class);
        assertThat(productResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        Long productId = Long.valueOf(productResponse.getBody().get("id").toString());
        var request = new CreateOrderRequest("Test Customer", "Test Address", null, "regular", null,
                List.of(new CreateOrderRequest.Item(productId, 2)));

        assertThat(restTemplate.postForEntity("/orders", request, Map.class).getStatusCode())
                .isEqualTo(HttpStatus.CREATED);
        assertThat(restTemplate.postForEntity("/orders", request, Map.class).getStatusCode())
                .isEqualTo(HttpStatus.CREATED);

        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM customers", Integer.class)).isEqualTo(1);
        Long customerId = jdbcTemplate.queryForObject("SELECT id FROM customers", Long.class);
        assertThat(jdbcTemplate.queryForList("SELECT customer_id FROM orders", Long.class))
                .containsExactly(customerId, customerId);
        assertThat(jdbcTemplate.queryForList("SELECT product_id FROM order_items", Long.class))
                .containsExactly(productId, productId);
        assertThat(jdbcTemplate.queryForList("SELECT quantity FROM order_items", Integer.class))
                .containsExactly(2, 2);
    }

    @Test
    void migrationPreservesExistingOrdersAndItemData() {
        migrateLegacySchema("1");
        jdbcTemplate.update("INSERT INTO lab2_legacy.products (name, price) VALUES ('Book', 20), ('Book', 20)");
        jdbcTemplate.update("""
                INSERT INTO lab2_legacy.orders (customer_full_name, customer_address, customer_phone)
                VALUES ('Customer', 'Address', NULL), ('Customer', 'Address', NULL), ('Customer', NULL, NULL)
                """);
        jdbcTemplate.update("""
                INSERT INTO lab2_legacy.order_items (order_id, product_name, product_price, quantity)
                VALUES (1, 'Book', 20, 2), (2, 'Missing book', 15, 3), (3, 'Book', 20, 1)
                """);

        migrateLegacySchema("2");

        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM lab2_legacy.customers", Integer.class)).isEqualTo(2);
        List<Long> customers = jdbcTemplate.queryForList("SELECT customer_id FROM lab2_legacy.orders ORDER BY id", Long.class);
        assertThat(customers).hasSize(3);
        assertThat(customers.get(0)).isEqualTo(customers.get(1)).isNotEqualTo(customers.get(2));
        assertThat(jdbcTemplate.queryForList("SELECT product_id FROM lab2_legacy.order_items ORDER BY id", Long.class))
                .containsExactly(1L, 3L, 1L);
        assertThat(jdbcTemplate.queryForList("""
                SELECT p.name FROM lab2_legacy.order_items oi JOIN lab2_legacy.products p ON p.id = oi.product_id
                ORDER BY oi.id
                """, String.class)).containsExactly("Book", "Missing book", "Book");
        assertThat(jdbcTemplate.queryForList("SELECT quantity FROM lab2_legacy.order_items ORDER BY id", Integer.class))
                .containsExactly(2, 3, 1);
    }

    private void migrateLegacySchema(String target) {
        Flyway.configure().dataSource(jdbcTemplate.getDataSource()).schemas("lab2_legacy")
                .locations("classpath:db/migration").target(target).load().migrate();
    }
}
