-- Functional index matching LOWER(email) queries in ProfileRepository
-- Prevents full sequential table scans on login, registration checks, and profile lookups.
CREATE INDEX IF NOT EXISTS idx_profiles_email_lower ON profiles (LOWER(email));
