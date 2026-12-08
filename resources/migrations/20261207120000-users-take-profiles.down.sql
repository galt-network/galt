CREATE TABLE members (
  id UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  name VARCHAR(255) NOT NULL,
  avatar TEXT,
  description TEXT,
  slug VARCHAR(64) UNIQUE,
  created_at timestamp default current_timestamp,
  deleted_at timestamp,
  location_id INTEGER
)
--;;
ALTER TABLE members ADD CONSTRAINT fk_members_location_id FOREIGN KEY (location_id) REFERENCES locations (id) ON DELETE SET NULL
--;;
INSERT INTO members (id, name, avatar, description, slug, location_id)
SELECT id, COALESCE(name, 'Member'), avatar, description, slug, location_id FROM users
--;;
DO $$
DECLARE
  fk record;
BEGIN
  FOR fk IN
    SELECT c.conname, c.conrelid, a.attname, c.confdeltype
    FROM pg_constraint c
    JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = c.conkey[1]
    WHERE c.contype = 'f' AND c.confrelid = 'users'::regclass
      AND (c.conrelid::regclass::text, a.attname) IN (('group_memberships', 'user_id'), ('assets', 'owner_user_id'),
        ('posts', 'author_id'), ('events', 'author_id'), ('comments', 'author_id'), ('invitations', 'inviting_user_id'))
  LOOP
    EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I', fk.conrelid::regclass, fk.conname);
    EXECUTE format('ALTER TABLE %s ADD CONSTRAINT %I FOREIGN KEY (%I) REFERENCES members (id) ON DELETE %s',
                   fk.conrelid::regclass, fk.conname, fk.attname,
                   CASE fk.confdeltype WHEN 'c' THEN 'CASCADE' WHEN 'n' THEN 'SET NULL'
                     WHEN 'r' THEN 'RESTRICT' WHEN 'd' THEN 'SET DEFAULT' ELSE 'NO ACTION' END);
  END LOOP;
END
$$
--;;
ALTER TABLE invitations RENAME CONSTRAINT invitations_inviting_user_id_fkey TO invitations_inviting_member_id_fkey
--;;
ALTER TABLE invitations RENAME COLUMN inviting_user_id TO inviting_member_id
--;;
ALTER TABLE assets RENAME CONSTRAINT assets_owner_user_id_fkey TO assets_owner_member_id_fkey
--;;
ALTER INDEX assets_owner_user_id_idx RENAME TO assets_owner_member_id_idx
--;;
ALTER TABLE assets RENAME COLUMN owner_user_id TO owner_member_id
--;;
ALTER TABLE group_memberships RENAME CONSTRAINT group_memberships_user_id_fkey TO group_memberships_member_id_fkey
--;;
ALTER TABLE group_memberships RENAME COLUMN user_id TO member_id
--;;
DROP INDEX users_search_idx
--;;
DROP INDEX users_name_trgm_idx
--;;
CREATE INDEX members_search_idx ON members USING GIN (to_tsvector('english', COALESCE(name, '') || ' ' || COALESCE(description, '')))
--;;
CREATE INDEX members_name_trgm_idx ON members USING GIN (name gin_trgm_ops)
--;;
ALTER TABLE users DROP COLUMN location_id
--;;
ALTER TABLE users DROP COLUMN description
--;;
ALTER TABLE users DROP COLUMN avatar
--;;
ALTER TABLE users DROP COLUMN slug
--;;
ALTER TABLE users DROP COLUMN name
--;;
ALTER TABLE users DROP COLUMN admin
