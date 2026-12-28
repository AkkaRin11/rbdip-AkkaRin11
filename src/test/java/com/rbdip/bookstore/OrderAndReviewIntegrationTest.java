package com.rbdip.bookstore;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.rbdip.bookstore.order.CreateOrderRequest;
import com.rbdip.bookstore.purchase.PurchaseHistory;
import com.rbdip.bookstore.reference.AbstractIntegrationTest;
import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import java.util.Map;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;

class OrderAndReviewIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private PurchaseHistory purchaseHistory;

    @Test
    void listsDistinctCustomersAndProductsWithOneQueryIncludingEmptyOrders() {
        Long firstProduct = createProduct("First book");
        Long secondProduct = createProduct("Second book");
        createOrder("First Customer", List.of(new CreateOrderRequest.Item(firstProduct, 2),
                new CreateOrderRequest.Item(secondProduct, 1)));
        createOrder("Second Customer", List.of(new CreateOrderRequest.Item(secondProduct, 3)));
        jdbcTemplate.update("""
                INSERT INTO customers (first_name, last_name) VALUES ('Empty', 'Customer')
                """);
        jdbcTemplate.update("""
                INSERT INTO orders (customer_id) SELECT id FROM customers WHERE first_name = 'Empty'
                """);

        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        var response = restTemplate.getForEntity("/orders", JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(1L);

        JsonNode orders = response.getBody();
        assertThat(orders.size()).isEqualTo(3);
        assertThat(orders.findValuesAsText("customerFullName"))
                .containsExactlyInAnyOrder("First Customer", "Second Customer", "Empty Customer");
        JsonNode firstItems = itemsFor(orders, "First Customer");
        assertThat(firstItems.size()).isEqualTo(2);
        assertThat(firstItems.findValuesAsText("productName")).containsExactlyInAnyOrder("First book", "Second book");
        assertThat(itemsFor(orders, "Second Customer").get(0).get("quantity").asInt()).isEqualTo(3);
        assertThat(itemsFor(orders, "Empty Customer").size()).isZero();
    }

    @Test
    void reviewPurchaseLookupMatchesBothAuthorAndProductAndKeepsReviewsAvailable() {
        Long purchased = createProduct("Purchased book");
        Long other = createProduct("Other book");
        createOrder("Review Author", List.of(new CreateOrderRequest.Item(purchased, 1)));

        assertThat(purchaseHistory.hasPurchased(purchased, "Review Author")).isTrue();
        assertThat(purchaseHistory.hasPurchased(other, "Review Author")).isFalse();
        assertThat(purchaseHistory.hasPurchased(purchased, "Other Author")).isFalse();
        assertThat(purchaseHistory.hasPurchased(purchased, null)).isFalse();

        String path = "/products/" + purchased + "/reviews";
        assertThat(restTemplate.postForEntity(path, Map.of("authorName", "Review Author", "rating", 5, "comment", "Good"),
                JsonNode.class).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(restTemplate.postForEntity(path, Map.of("authorName", "Other Author", "rating", 4),
                JsonNode.class).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(restTemplate.postForEntity(path, Map.of("rating", 3), JsonNode.class).getStatusCode())
                .isEqualTo(HttpStatus.CREATED);

        var response = restTemplate.getForEntity(path, JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().findValuesAsText("authorName"))
                .containsExactlyInAnyOrder("Review Author", "Other Author", "anonymous");
        assertThat(response.getBody().findValuesAsText("comment")).containsExactlyInAnyOrder("Good", "", "");
    }

    @Test
    void rejectsInvalidOrdersWithoutCreatingCustomersOrdersOrItems() {
        Long productId = createProduct("Test book");
        var validItem = new CreateOrderRequest.Item(productId, 1);
        List<CreateOrderRequest.Item> validItems = List.of(validItem);
        assertRejected(new CreateOrderRequest(null, "Address", null, null, null, validItems),
                "customerFullName is required");
        assertRejected(new CreateOrderRequest("Customer", " ", null, null, null, validItems),
                "customerAddress is required");
        assertRejected(new CreateOrderRequest("Customer", "Address", null, null, null, null),
                "order must contain at least one item");
        assertRejected(new CreateOrderRequest("Customer", "Address", null, null, null,
                List.of(validItem, new CreateOrderRequest.Item(productId, 0))), "quantity must be positive");
        Long missingProductId = productId + 1;
        assertRejected(new CreateOrderRequest("Customer", "Address", null, null, null,
                List.of(validItem, new CreateOrderRequest.Item(missingProductId, 1))),
                "product " + missingProductId + " not found");

        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM customers", Integer.class)).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM orders", Integer.class)).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM order_items", Integer.class)).isZero();
    }

    @Test
    void usesDefaultQuantityWhenOmitted() {
        Long productId = createProduct("Default quantity book");
        var request = new CreateOrderRequest("Customer", "Address", null, null, null,
                List.of(new CreateOrderRequest.Item(productId, null)));
        assertThat(restTemplate.postForEntity("/orders", request, JsonNode.class).getStatusCode())
                .isEqualTo(HttpStatus.CREATED);
        var response = restTemplate.getForEntity("/orders", JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(itemsFor(response.getBody(), "Customer").get(0).get("quantity").asInt()).isEqualTo(1);
    }

    private void assertRejected(CreateOrderRequest request, String error) {
        var response = restTemplate.postForEntity("/orders", request, JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().get("error").asText()).isEqualTo(error);
    }

    private Long createProduct(String name) {
        var response = restTemplate.postForEntity("/products", Map.of("name", name, "price", "10.00"), JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return response.getBody().get("id").asLong();
    }

    private void createOrder(String name, List<CreateOrderRequest.Item> items) {
        var request = new CreateOrderRequest(name, "Address", null, "regular", null, items);
        assertThat(restTemplate.postForEntity("/orders", request, JsonNode.class).getStatusCode())
                .isEqualTo(HttpStatus.CREATED);
    }

    private JsonNode itemsFor(JsonNode orders, String name) {
        for (JsonNode order : orders) {
            if (name.equals(order.get("customerFullName").asText())) {
                return order.get("items");
            }
        }
        throw new AssertionError("Order not found for " + name);
    }
}
