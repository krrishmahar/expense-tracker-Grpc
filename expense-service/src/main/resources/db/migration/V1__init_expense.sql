CREATE TABLE IF NOT EXISTS categories (
    category_id UUID PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    type VARCHAR(255) NOT NULL,
    owner_email VARCHAR(255) NOT NULL,
    CONSTRAINT uk_category_owner_name_type UNIQUE (owner_email, name, type)
);

CREATE INDEX IF NOT EXISTS idx_category_owner_email ON categories (owner_email);

CREATE TABLE IF NOT EXISTS income (
    income_id UUID PRIMARY KEY,
    owner_email VARCHAR(255) NOT NULL,
    amount NUMERIC(19, 4) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uk_income_owner_email UNIQUE (owner_email)
);

CREATE TABLE IF NOT EXISTS transactions (
    transaction_id UUID PRIMARY KEY,
    amount NUMERIC(19, 4) NOT NULL CHECK (amount > 0),
    category_id UUID NOT NULL REFERENCES categories (category_id),
    type VARCHAR(255) NOT NULL,
    description VARCHAR(500),
    occurred_at TIMESTAMPTZ NOT NULL,
    owner_email VARCHAR(255) NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_transaction_owner_date ON transactions (owner_email, occurred_at);
