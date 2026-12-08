CREATE TABLE identities (
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  method VARCHAR(16) NOT NULL,
  pub_key TEXT NOT NULL,
  created_at timestamp default current_timestamp,
  last_used_at BIGINT NOT NULL,
  PRIMARY KEY (user_id, method),
  UNIQUE (method, pub_key)
)
--;;
INSERT INTO identities (user_id, method, pub_key, created_at, last_used_at)
SELECT id, 'lightning', pub_key, created_at, COALESCE((extract(epoch FROM created_at) * 1000)::bigint, 0)
FROM users
WHERE pub_key IS NOT NULL
--;;
ALTER TABLE users DROP COLUMN pub_key
--;;
CREATE TABLE login_challenges (
  id UUID PRIMARY KEY DEFAULT uuidv7(),
  method VARCHAR(16) NOT NULL,
  purpose VARCHAR(16) NOT NULL,
  challenge TEXT NOT NULL UNIQUE,
  user_id UUID REFERENCES users(id) ON DELETE CASCADE,
  session_key TEXT,
  expires_at BIGINT NOT NULL,
  used_at BIGINT,
  created_user BOOLEAN NOT NULL DEFAULT FALSE,
  completed_at BIGINT
)
--;;
CREATE TABLE sessions (
  id TEXT PRIMARY KEY,
  data TEXT NOT NULL,
  expires_at timestamp NOT NULL
)
