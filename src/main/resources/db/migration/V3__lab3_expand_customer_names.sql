ALTER TABLE customers
    ADD COLUMN first_name VARCHAR(255),
    ADD COLUMN last_name VARCHAR(255);

CREATE FUNCTION split_customer_name(full_name TEXT) RETURNS TEXT[]
LANGUAGE SQL IMMUTABLE STRICT
AS $$
    SELECT CASE
        WHEN strpos(full_name, ' ') BETWEEN 1 AND char_length(full_name) - 1
            THEN ARRAY[left(full_name, strpos(full_name, ' ') - 1), substr(full_name, strpos(full_name, ' ') + 1)]
        ELSE ARRAY[full_name, '']
    END;
$$;

CREATE FUNCTION synchronize_customer_names() RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    parts TEXT[];
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.full_name IS NOT NULL THEN
            parts := split_customer_name(NEW.full_name);
            NEW.first_name := parts[1];
            NEW.last_name := parts[2];
        ELSE
            NEW.full_name := CASE WHEN NEW.last_name = '' THEN NEW.first_name
                ELSE NEW.first_name || ' ' || NEW.last_name END;
        END IF;
    ELSIF NEW.full_name IS DISTINCT FROM OLD.full_name
            OR NEW.first_name IS NULL OR NEW.last_name IS NULL THEN
        parts := split_customer_name(NEW.full_name);
        NEW.first_name := parts[1];
        NEW.last_name := parts[2];
    ELSIF NEW.first_name IS DISTINCT FROM OLD.first_name OR NEW.last_name IS DISTINCT FROM OLD.last_name THEN
        NEW.full_name := CASE WHEN NEW.last_name = '' THEN NEW.first_name
            ELSE NEW.first_name || ' ' || NEW.last_name END;
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER customers_synchronize_names
BEFORE INSERT OR UPDATE ON customers
FOR EACH ROW EXECUTE FUNCTION synchronize_customer_names();

ALTER TABLE customers
    ADD CONSTRAINT customers_first_name_required CHECK (first_name IS NOT NULL) NOT VALID,
    ADD CONSTRAINT customers_last_name_required CHECK (last_name IS NOT NULL) NOT VALID,
    ADD CONSTRAINT customers_name_length CHECK (
        char_length(first_name) + char_length(last_name) + CASE WHEN last_name = '' THEN 0 ELSE 1 END <= 255
    ) NOT VALID;

CREATE UNIQUE INDEX customers_name_parts_contact_idx
    ON customers (first_name, last_name, address, phone) NULLS NOT DISTINCT
    WHERE first_name IS NOT NULL AND last_name IS NOT NULL;
