ALTER TABLE users DROP CONSTRAINT IF EXISTS users_slug_key
--;;
ALTER TABLE users RENAME COLUMN slug TO handle
--;;
UPDATE users SET handle = NULL WHERE handle = ''
--;;
CREATE UNIQUE INDEX users_handle_lower_key ON users (lower(handle)) WHERE handle IS NOT NULL
--;;
-- keep the search index expression aligned with doc-text in
-- src/galt/connect/adapters/db_search_repository.clj
DROP INDEX IF EXISTS users_search_idx
--;;
CREATE INDEX users_search_idx ON users USING GIN (to_tsvector('english', COALESCE(name, '') || ' ' || COALESCE(handle, '') || ' ' || COALESCE(description, '')))
