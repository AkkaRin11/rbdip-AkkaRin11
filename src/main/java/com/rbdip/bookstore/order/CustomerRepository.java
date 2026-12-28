package com.rbdip.bookstore.order;

import jakarta.persistence.EntityManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CustomerRepository {

    private final JdbcTemplate jdbcTemplate;
    private final EntityManager entityManager;

    public CustomerRepository(JdbcTemplate jdbcTemplate, EntityManager entityManager) {
        this.jdbcTemplate = jdbcTemplate;
        this.entityManager = entityManager;
    }

    public Customer findOrCreate(String fullName, String address, String phone) {
        Long id = jdbcTemplate.queryForObject("""
                WITH name_parts AS (SELECT split_customer_name(?) AS parts)
                INSERT INTO customers (first_name, last_name, address, phone)
                SELECT parts[1], parts[2], ?, ? FROM name_parts
                ON CONFLICT (first_name, last_name, address, phone)
                    WHERE first_name IS NOT NULL AND last_name IS NOT NULL
                DO UPDATE SET first_name = EXCLUDED.first_name
                RETURNING id
                """, Long.class, fullName, address, phone);
        return entityManager.getReference(Customer.class, id);
    }
}
