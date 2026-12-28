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
                INSERT INTO customers (full_name, address, phone)
                VALUES (?, ?, ?)
                ON CONFLICT (full_name, address, phone)
                DO UPDATE SET full_name = EXCLUDED.full_name
                RETURNING id
                """, Long.class, fullName, address, phone);
        return entityManager.getReference(Customer.class, id);
    }
}
