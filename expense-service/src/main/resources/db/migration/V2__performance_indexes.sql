-- Functional & FK indexes matching LOWER(owner_email) queries and category FK checks.
-- Prevents sequential table scans across transactions, categories, and income lookups.
CREATE INDEX IF NOT EXISTS idx_categories_owner_lower ON categories (LOWER(owner_email));
CREATE INDEX IF NOT EXISTS idx_income_owner_lower ON income (LOWER(owner_email));
CREATE INDEX IF NOT EXISTS idx_transactions_owner_lower_date ON transactions (LOWER(owner_email), occurred_at DESC);
CREATE INDEX IF NOT EXISTS idx_transactions_owner_lower_type ON transactions (LOWER(owner_email), type);
CREATE INDEX IF NOT EXISTS idx_transactions_category_id ON transactions (category_id);
