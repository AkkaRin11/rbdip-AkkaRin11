DROP TRIGGER customers_synchronize_names ON customers;
DROP FUNCTION synchronize_customer_names();

ALTER TABLE customers
    ALTER COLUMN first_name SET NOT NULL,
    ALTER COLUMN last_name SET NOT NULL,
    DROP COLUMN full_name;

ALTER TABLE customers
    DROP CONSTRAINT customers_first_name_required,
    DROP CONSTRAINT customers_last_name_required;
