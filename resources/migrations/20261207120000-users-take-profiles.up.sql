ALTER TABLE users
  ADD COLUMN name VARCHAR(255),
  ADD COLUMN slug VARCHAR(64) UNIQUE,
  ADD COLUMN avatar TEXT,
  ADD COLUMN description TEXT,
  ADD COLUMN location_id INTEGER REFERENCES locations(id) ON DELETE SET NULL,
  ADD COLUMN admin BOOLEAN NOT NULL DEFAULT FALSE
--;;
UPDATE users u
SET name = m.name, slug = m.slug, avatar = m.avatar, description = m.description, location_id = m.location_id
FROM members m
WHERE m.id = u.id
--;;
ALTER TABLE group_memberships RENAME COLUMN member_id TO user_id
--;;
ALTER TABLE group_memberships RENAME CONSTRAINT group_memberships_member_id_fkey TO group_memberships_user_id_fkey
--;;
ALTER TABLE assets RENAME COLUMN owner_member_id TO owner_user_id
--;;
ALTER TABLE assets RENAME CONSTRAINT assets_owner_member_id_fkey TO assets_owner_user_id_fkey
--;;
ALTER INDEX assets_owner_member_id_idx RENAME TO assets_owner_user_id_idx
--;;
ALTER TABLE invitations RENAME COLUMN inviting_member_id TO inviting_user_id
--;;
ALTER TABLE invitations RENAME CONSTRAINT invitations_inviting_member_id_fkey TO invitations_inviting_user_id_fkey
--;;
DO $$
DECLARE
  fk record;
BEGIN
  FOR fk IN
    SELECT c.conname, c.conrelid, a.attname, c.confdeltype
    FROM pg_constraint c
    JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = c.conkey[1]
    WHERE c.contype = 'f' AND c.confrelid = 'members'::regclass
  LOOP
    EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I', fk.conrelid::regclass, fk.conname);
    EXECUTE format('ALTER TABLE %s ADD CONSTRAINT %I FOREIGN KEY (%I) REFERENCES users (id) ON DELETE %s',
                   fk.conrelid::regclass, fk.conname, fk.attname,
                   CASE fk.confdeltype WHEN 'c' THEN 'CASCADE' WHEN 'n' THEN 'SET NULL'
                     WHEN 'r' THEN 'RESTRICT' WHEN 'd' THEN 'SET DEFAULT' ELSE 'NO ACTION' END);
  END LOOP;
END
$$
--;;
DROP INDEX members_search_idx
--;;
DROP INDEX members_name_trgm_idx
--;;
-- the tsvector expression must stay identical to doc-text in
-- src/galt/connect/adapters/db_search_repository.clj, or the planner ignores it.
CREATE INDEX users_search_idx ON users USING GIN (to_tsvector('english', COALESCE(name, '') || ' ' || COALESCE(description, '')))
--;;
CREATE INDEX users_name_trgm_idx ON users USING GIN (name gin_trgm_ops)
--;;
DROP TABLE members
