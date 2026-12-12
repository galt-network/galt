DROP INDEX IF EXISTS users_search_idx
--;;
CREATE INDEX users_search_idx ON users USING GIN (to_tsvector('english', COALESCE(name, '') || ' ' || COALESCE(description, '')))
--;;
DROP INDEX IF EXISTS users_handle_lower_key
--;;
ALTER TABLE users RENAME COLUMN handle TO slug
--;;
ALTER TABLE users ADD CONSTRAINT users_slug_key UNIQUE (slug)
