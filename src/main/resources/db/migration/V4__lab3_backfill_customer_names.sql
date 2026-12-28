UPDATE customers
SET first_name = (split_customer_name(full_name))[1],
    last_name = (split_customer_name(full_name))[2]
WHERE first_name IS NULL OR last_name IS NULL;

ALTER TABLE customers VALIDATE CONSTRAINT customers_first_name_required;
ALTER TABLE customers VALIDATE CONSTRAINT customers_last_name_required;
ALTER TABLE customers VALIDATE CONSTRAINT customers_name_length;
